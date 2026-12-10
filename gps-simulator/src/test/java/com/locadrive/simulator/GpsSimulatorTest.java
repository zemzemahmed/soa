package com.locadrive.simulator;

import com.locadrive.flotte.grpc.FlotteServiceGrpc;
import com.locadrive.flotte.grpc.TelemetrieRequest;
import com.locadrive.flotte.grpc.TelemetrieResponse;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpsSimulatorTest {

    private Server server;
    private ManagedChannel channel;
    private List<TelemetrieRequest> capturedRequests;
    private AtomicBoolean rejectUnknownVehicle;

    @BeforeEach
    void setUp() throws Exception {
        capturedRequests = new CopyOnWriteArrayList<>();
        rejectUnknownVehicle = new AtomicBoolean(false);

        String serverName = InProcessServerBuilder.generateName();
        FlotteServiceGrpc.FlotteServiceImplBase testService = new FlotteServiceGrpc.FlotteServiceImplBase() {
            @Override
            public StreamObserver<TelemetrieRequest> envoyerTelemetrie(
                    StreamObserver<TelemetrieResponse> responseObserver) {
                return new StreamObserver<>() {
                    private long count = 0;
                    private boolean failed = false;

                    @Override
                    public void onNext(TelemetrieRequest value) {
                        if (failed) {
                            return;
                        }
                        if (rejectUnknownVehicle.get() && "VH-999".equals(value.getVehiculeId())) {
                            failed = true;
                            responseObserver.onError(Status.NOT_FOUND
                                    .withDescription("Vehicule introuvable : VH-999")
                                    .asRuntimeException());
                            return;
                        }
                        capturedRequests.add(value);
                        count++;
                    }

                    @Override
                    public void onError(Throwable t) {
                    }

                    @Override
                    public void onCompleted() {
                        if (!failed) {
                            responseObserver.onNext(TelemetrieResponse.newBuilder()
                                    .setSuccess(true)
                                    .setNombreMesuresRecues(count)
                                    .setMessage("OK (" + count + ")")
                                    .build());
                            responseObserver.onCompleted();
                        }
                    }
                };
            }
        };

        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(testService)
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName)
                .directExecutor()
                .build();
    }

    @AfterEach
    void tearDown() throws Exception {
        channel.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
    }

    @Test
    void shouldStreamConfiguredNumberOfGpsMeasurementsAndReturnSummary() {
        VehicleSimulationConfig config = new VehicleSimulationConfig(
                "VH-102",
                5,
                Duration.ofMillis(10),
                35.6781,
                10.0963,
                60.0,
                0.0002,
                0.0003);

        try (GpsSimulator simulator = new GpsSimulator(channel)) {
            SimulationResult result = simulator.simulateVehicle(config);

            assertTrue(result.success());
            assertEquals("VH-102", result.vehiculeId());
            assertEquals(5L, result.sentCount());
            assertEquals(5L, result.serverReceivedCount());
            assertEquals(5, capturedRequests.size());

            assertEquals(35.6781, capturedRequests.get(0).getLatitude(), 1e-6);
            assertEquals(35.6789, capturedRequests.get(4).getLatitude(), 1e-6);
            assertEquals(10.0975, capturedRequests.get(4).getLongitude(), 1e-6);
            assertEquals(0.0, capturedRequests.get(0).getKilometrage(), 1e-6);
            assertTrue(result.lastKilometrage() > 0.1, "Mileage must accumulate across steps");

            double previousKm = -1.0;
            for (TelemetrieRequest req : capturedRequests) {
                assertTrue(req.getVitesse() >= 0.0 && req.getVitesse() <= 130.0);
                assertTrue(req.getKilometrage() > previousKm, "Kilometrage must increase monotonically");
                previousKm = req.getKilometrage();
                // Must parse cleanly as ISO-8601 Instant
                Instant.parse(req.getTimestamp());
            }
        }
    }

    @Test
    void shouldSimulateMultipleVehiclesConcurrently() {
        List<VehicleSimulationConfig> configs = List.of(
                new VehicleSimulationConfig("VH-101", 4, Duration.ofMillis(5), 35.67, 10.09, 50.0, 0.0002, 0.0003),
                new VehicleSimulationConfig("VH-102", 4, Duration.ofMillis(5), 35.68, 10.10, 55.0, 0.0002, 0.0003),
                new VehicleSimulationConfig("VH-103", 4, Duration.ofMillis(5), 35.69, 10.11, 60.0, 0.0002, 0.0003)
        );

        try (GpsSimulator simulator = new GpsSimulator(channel)) {
            List<SimulationResult> results = simulator.simulateVehicles(configs);
            assertEquals(3, results.size());
            assertEquals(12, capturedRequests.size());
            assertTrue(results.stream().allMatch(r -> r.success() && r.serverReceivedCount() == 4));
        }
    }

    @Test
    void shouldPropagateServerRejectionAsGpsSimulationException() {
        rejectUnknownVehicle.set(true);
        VehicleSimulationConfig config = new VehicleSimulationConfig(
                "VH-999", 3, Duration.ofMillis(5), 35.6781, 10.0963, 50.0, 0.0002, 0.0003);

        try (GpsSimulator simulator = new GpsSimulator(channel)) {
            GpsSimulationException ex = assertThrows(
                    GpsSimulationException.class,
                    () -> simulator.simulateVehicle(config));
            assertEquals(Status.Code.NOT_FOUND, ex.getStatusCode());
        }
    }

    @Test
    void shouldValidateSimulationConfiguration() {
        assertThrows(IllegalArgumentException.class, () ->
                new VehicleSimulationConfig(" ", 5, Duration.ofMillis(10), 35.0, 10.0, 50.0, 0.0002, 0.0003));
        assertThrows(IllegalArgumentException.class, () ->
                new VehicleSimulationConfig("VH-101", 0, Duration.ofMillis(10), 35.0, 10.0, 50.0, 0.0002, 0.0003));
        assertThrows(IllegalArgumentException.class, () ->
                new VehicleSimulationConfig("VH-101", 5, Duration.ofMillis(10), 95.0, 10.0, 50.0, 0.0002, 0.0003));
    }

    @Test
    void shouldReplayGpxRouteComputingDistanceMileageAndSpeed() throws Exception {
        List<GpxRouteReader.GpxPoint> gpxPoints;
        try (var in = GpsSimulatorTest.class.getResourceAsStream("/sample-tunisia-route.gpx")) {
            gpxPoints = GpxRouteReader.readTrackPoints(in);
        }
        VehicleSimulationConfig config = VehicleSimulationConfig.forGpxRoute(
                "VH-102", Duration.ofMillis(1000), gpxPoints);

        try (GpsSimulator simulator = new GpsSimulator(channel)) {
            SimulationResult result = simulator.simulateVehicle(
                    new VehicleSimulationConfig(
                            config.vehiculeId(),
                            config.measurementCount(),
                            Duration.ofMillis(5),
                            config.startLatitude(),
                            config.startLongitude(),
                            config.baseSpeedKmh(),
                            0.0,
                            0.0,
                            0.0,
                            gpxPoints),
                    null);

            assertTrue(result.success());
            assertEquals(gpxPoints.size(), result.sentCount());
            assertEquals(gpxPoints.size(), result.serverReceivedCount());
            assertEquals(gpxPoints.size(), capturedRequests.size());
            assertEquals(0.0, capturedRequests.getFirst().getKilometrage(), 1e-6);
            assertEquals(0.0, capturedRequests.getFirst().getVitesse(), 1e-6);
            for (int i = 0; i < gpxPoints.size(); i++) {
                assertEquals(gpxPoints.get(i).latitude(), capturedRequests.get(i).getLatitude(), 1e-6);
                assertEquals(gpxPoints.get(i).longitude(), capturedRequests.get(i).getLongitude(), 1e-6);
                if (i > 0) {
                    assertTrue(capturedRequests.get(i).getKilometrage() > capturedRequests.get(i - 1).getKilometrage());
                    assertTrue(capturedRequests.get(i).getVitesse() > 0.0);
                }
            }
        }
    }
}
