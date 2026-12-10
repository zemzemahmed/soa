package com.locadrive.simulator;

import com.locadrive.flotte.grpc.FlotteServiceGrpc;
import com.locadrive.flotte.grpc.TelemetrieRequest;
import com.locadrive.flotte.grpc.TelemetrieResponse;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Software GPS simulator sending synthetic coordinates over gRPC Client Streaming ({@code EnvoyerTelemetrie}).
 */
public class GpsSimulator implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(GpsSimulator.class);

    private final ManagedChannel channel;
    private final boolean ownsChannel;

    public GpsSimulator(String host, int port) {
        Objects.requireNonNull(host, "host must not be null");
        if (port <= 0 || port > 65535) {
            throw new IllegalArgumentException("Invalid port: " + port);
        }
        this.channel = Grpc.newChannelBuilderForAddress(host, port, InsecureChannelCredentials.create())
                .build();
        this.ownsChannel = true;
    }

    public GpsSimulator(ManagedChannel channel) {
        this.channel = Objects.requireNonNull(channel, "channel must not be null");
        this.ownsChannel = false;
    }

    /**
     * Runs a single vehicle GPS simulation sequentially on its own gRPC client stream.
     */
    public SimulationResult simulateVehicle(VehicleSimulationConfig config) {
        return simulateVehicle(config, null);
    }

    /**
     * Runs a single vehicle GPS simulation with an optional gRPC stream deadline.
     */
    public SimulationResult simulateVehicle(VehicleSimulationConfig config, Duration streamDeadline) {
        Objects.requireNonNull(config, "config must not be null");

        CountDownLatch finishedLatch = new CountDownLatch(1);
        AtomicReference<TelemetrieResponse> responseRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        FlotteServiceGrpc.FlotteServiceStub asyncStub = FlotteServiceGrpc.newStub(channel);
        if (streamDeadline != null) {
            asyncStub = asyncStub.withDeadlineAfter(streamDeadline.toMillis(), TimeUnit.MILLISECONDS);
        }

        StreamObserver<TelemetrieResponse> responseObserver = new StreamObserver<>() {
            @Override
            public void onNext(TelemetrieResponse value) {
                responseRef.set(value);
            }

            @Override
            public void onError(Throwable t) {
                errorRef.set(t);
                finishedLatch.countDown();
            }

            @Override
            public void onCompleted() {
                finishedLatch.countDown();
            }
        };

        StreamObserver<TelemetrieRequest> requestObserver = asyncStub.envoyerTelemetrie(responseObserver);

        boolean gpxMode = config.hasGpxRoute();
        List<GpxRouteReader.GpxPoint> gpxPoints = config.gpxRoute();
        int totalSteps = gpxMode ? gpxPoints.size() : config.measurementCount();

        double latitude = gpxMode ? gpxPoints.getFirst().latitude() : config.startLatitude();
        double longitude = gpxMode ? gpxPoints.getFirst().longitude() : config.startLongitude();
        double lastSpeed = gpxMode ? 0.0 : config.baseSpeedKmh();
        double kilometrage = config.initialKilometrage();
        long sentCount = 0;

        try {
            for (int i = 0; i < totalSteps; i++) {
                if (errorRef.get() != null || finishedLatch.getCount() == 0) {
                    break;
                }
                if (gpxMode) {
                    GpxRouteReader.GpxPoint point = gpxPoints.get(i);
                    if (i == 0) {
                        latitude = point.latitude();
                        longitude = point.longitude();
                        lastSpeed = 0.0;
                    } else {
                        double prevLat = latitude;
                        double prevLon = longitude;
                        latitude = point.latitude();
                        longitude = point.longitude();
                        double segmentKm = GeoDistance.haversineKm(prevLat, prevLon, latitude, longitude);
                        kilometrage = roundKilometrage(kilometrage + segmentKm);
                        lastSpeed = computeGpxSpeedKmh(segmentKm, config.interval());
                    }
                } else {
                    if (i > 0) {
                        double prevLat = latitude;
                        double prevLon = longitude;
                        latitude = clampLatitude(latitude + config.latitudeStep());
                        longitude = wrapLongitude(longitude + config.longitudeStep());
                        kilometrage = roundKilometrage(
                                kilometrage + GeoDistance.haversineKm(prevLat, prevLon, latitude, longitude));
                    }
                    lastSpeed = computeRealisticSpeed(config.baseSpeedKmh(), i);
                }
                String timestamp = Instant.now().toString();

                TelemetrieRequest measurement = TelemetrieRequest.newBuilder()
                        .setVehiculeId(config.vehiculeId())
                        .setLatitude(latitude)
                        .setLongitude(longitude)
                        .setVitesse(lastSpeed)
                        .setKilometrage(kilometrage)
                        .setTimestamp(timestamp)
                        .build();

                requestObserver.onNext(measurement);
                sentCount++;

                System.out.printf("[GPS %s] Mesure #%d -> lat=%.6f, lon=%.6f, vitesse=%.1f km/h, km=%.3f km, ts=%s%n",
                        config.vehiculeId(), sentCount, latitude, longitude, lastSpeed, kilometrage, timestamp);
                log.debug("Mesure envoyee : vehicule={}, seq={}, lat={}, lon={}, vitesse={}, km={}",
                        config.vehiculeId(), sentCount, latitude, longitude, lastSpeed, kilometrage);

                if (i < totalSteps - 1 && !config.interval().isZero()) {
                    Thread.sleep(config.interval().toMillis());
                }
            }

            if (errorRef.get() == null) {
                requestObserver.onCompleted();
            }

            long waitSeconds = Math.max(10L, config.interval().toSeconds() * totalSteps + 10L);
            if (!finishedLatch.await(waitSeconds, TimeUnit.SECONDS)) {
                requestObserver.onError(new RuntimeException("Timeout waiting for server telemetry summary"));
                throw new GpsSimulationException(
                        "Delai depasse en attendant la reponse du serveur pour " + config.vehiculeId(),
                        Status.Code.DEADLINE_EXCEEDED,
                        null);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            requestObserver.onError(e);
            throw new GpsSimulationException("Simulation GPS interrompue pour " + config.vehiculeId(), e);
        } catch (RuntimeException e) {
            if (!(e instanceof GpsSimulationException)) {
                requestObserver.onError(e);
            }
            throw e;
        }

        Throwable streamError = errorRef.get();
        if (streamError != null) {
            Status status = Status.fromThrowable(streamError);
            throw new GpsSimulationException(
                    "Erreur gRPC [" + status.getCode() + "] pendant simulation GPS de "
                            + config.vehiculeId() + " : " + status.getDescription(),
                    status.getCode(),
                    streamError);
        }

        TelemetrieResponse serverResponse = responseRef.get();
        if (serverResponse == null) {
            throw new GpsSimulationException(
                    "Aucune reponse recue du serveur pour " + config.vehiculeId(),
                    Status.Code.INTERNAL,
                    null);
        }

        System.out.printf("[Serveur -> %s] success=%s | mesuresRecues=%d | message=%s%n",
                config.vehiculeId(),
                serverResponse.getSuccess(),
                serverResponse.getNombreMesuresRecues(),
                serverResponse.getMessage());

        return new SimulationResult(
                config.vehiculeId(),
                serverResponse.getSuccess(),
                sentCount,
                serverResponse.getNombreMesuresRecues(),
                serverResponse.getMessage(),
                latitude,
                longitude,
                lastSpeed,
                kilometrage);
    }

    /**
     * Simulates multiple vehicles concurrently, each over its own gRPC client stream.
     */
    public List<SimulationResult> simulateVehicles(List<VehicleSimulationConfig> configs) {
        Objects.requireNonNull(configs, "configs must not be null");
        if (configs.isEmpty()) {
            return List.of();
        }
        if (configs.size() == 1) {
            return List.of(simulateVehicle(configs.getFirst()));
        }

        List<SimulationResult> results = new ArrayList<>(configs.size());
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<SimulationResult>> futures = new ArrayList<>(configs.size());
            for (VehicleSimulationConfig config : configs) {
                futures.add(executor.submit(() -> simulateVehicle(config)));
            }
            for (Future<SimulationResult> future : futures) {
                try {
                    results.add(future.get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new GpsSimulationException("Simulation multi-vehicules interrompue", e);
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof GpsSimulationException gse) {
                        throw gse;
                    }
                    throw new GpsSimulationException("Erreur lors de la simulation multi-vehicules", e.getCause());
                }
            }
        }
        return results;
    }

    private static double computeGpxSpeedKmh(double distanceKm, Duration interval) {
        long effectiveMillis = (interval == null || interval.isZero()) ? 1000L : interval.toMillis();
        double hours = effectiveMillis / 3_600_000.0;
        double speedKmh = distanceKm / hours;
        return Math.round(Math.max(0.0, Math.min(130.0, speedKmh)) * 10.0) / 10.0;
    }

    private static double computeRealisticSpeed(double baseSpeedKmh, int stepIndex) {
        double variation = 10.0 * Math.sin(stepIndex * 0.45) + 3.0 * Math.cos(stepIndex * 0.2);
        double speed = Math.max(0.0, Math.min(130.0, baseSpeedKmh + variation));
        return Math.round(speed * 10.0) / 10.0;
    }

    private static double roundKilometrage(double km) {
        return Math.round(km * 10_000.0) / 10_000.0;
    }

    private static double clampLatitude(double lat) {
        return Math.max(-90.0, Math.min(90.0, lat));
    }

    private static double wrapLongitude(double lon) {
        if (lon > 180.0) {
            return lon - 360.0;
        }
        if (lon < -180.0) {
            return lon + 360.0;
        }
        return lon;
    }

    @Override
    public void close() {
        if (ownsChannel) {
            channel.shutdown();
            try {
                if (!channel.awaitTermination(5, TimeUnit.SECONDS)) {
                    channel.shutdownNow();
                }
            } catch (InterruptedException e) {
                channel.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }
}
