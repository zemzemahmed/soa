package com.locadrive.flotte.client;

import com.locadrive.flotte.grpc.FlotteServiceGrpc;
import com.locadrive.flotte.grpc.PositionResponse;
import com.locadrive.flotte.grpc.SuivrePositionRequest;
import io.grpc.Context;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

import java.util.Iterator;
import java.util.concurrent.TimeUnit;

/**
 * CLI tracking test client demonstrating Server Streaming ({@code SuivrePosition}).
 */
public final class TrackingClientApplication {

    private TrackingClientApplication() {
    }

    public static void main(String[] args) throws InterruptedException {
        String host = firstNonBlank(
                System.getProperty("flotte.host"),
                System.getenv("FLOTTE_HOST"),
                "localhost");
        int port = parseInt(
                firstNonBlank(System.getProperty("flotte.port"), System.getenv("FLOTTE_PORT"), "9090"));
        String vehiculeId = firstNonBlank(
                System.getProperty("flotte.vehicle"),
                System.getenv("FLOTTE_VEHICLE"),
                "VH-102");
        int maxUpdates = parseInt(
                firstNonBlank(System.getProperty("flotte.maxUpdates"), System.getenv("TRACKING_MAX_UPDATES"), "0"));

        if (args != null) {
            for (String arg : args) {
                if (arg.startsWith("--host=")) {
                    host = arg.substring("--host=".length());
                } else if (arg.startsWith("--port=")) {
                    port = Integer.parseInt(arg.substring("--port=".length()));
                } else if (arg.startsWith("--vehicle=")) {
                    vehiculeId = arg.substring("--vehicle=".length());
                } else if (arg.startsWith("--max=")) {
                    maxUpdates = Integer.parseInt(arg.substring("--max=".length()));
                } else if (!arg.startsWith("--")) {
                    vehiculeId = arg;
                }
            }
        }

        ManagedChannel channel = Grpc.newChannelBuilderForAddress(host, port, InsecureChannelCredentials.create())
                .build();

        Thread shutdownHook = new Thread(() -> {
            if (!channel.isShutdown()) {
                channel.shutdownNow();
            }
        }, "tracking-client-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdownHook);

        System.out.printf("Connexion au flux de suivi GPS sur %s:%d pour le vehicule %s...%n",
                host, port, vehiculeId);

        FlotteServiceGrpc.FlotteServiceBlockingStub stub = FlotteServiceGrpc.newBlockingStub(channel);
        SuivrePositionRequest request = SuivrePositionRequest.newBuilder()
                .setVehiculeId(vehiculeId)
                .build();

        try (Context.CancellableContext cancellableContext = Context.current().withCancellation()) {
            final String targetVehicle = vehiculeId;
            final int targetMax = maxUpdates;
            cancellableContext.run(() -> {
                Iterator<PositionResponse> stream = stub.suivrePosition(request);
                int count = 0;
                while (stream.hasNext()) {
                    PositionResponse pos = stream.next();
                    count++;
                    System.out.printf("[Suivi #%d] Vehicule=%s | lat=%.6f | lon=%.6f | vitesse=%.1f km/h | km=%.3f km | ts=%s%n",
                            count,
                            pos.getVehiculeId(),
                            pos.getLatitude(),
                            pos.getLongitude(),
                            pos.getVitesse(),
                            pos.getKilometrage(),
                            pos.getTimestamp());
                    if (targetMax > 0 && count >= targetMax) {
                        System.out.println("Nombre maximum de mises a jour atteint (" + targetVehicle + "), arret du suivi.");
                        cancellableContext.cancel(null);
                        break;
                    }
                }
            });
            System.out.println("Flux de suivi termine.");
        } catch (StatusRuntimeException ex) {
            if (ex.getStatus().getCode() == Status.Code.CANCELLED) {
                System.out.println("Flux de suivi annule.");
            } else {
                System.err.printf("Erreur gRPC [%s] : %s%n",
                        ex.getStatus().getCode(), ex.getStatus().getDescription());
                System.exit(1);
            }
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook);
            } catch (IllegalStateException ignored) {
                // JVM is already shutting down.
            }
            channel.shutdown().awaitTermination(3, TimeUnit.SECONDS);
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private static int parseInt(String value) {
        return Integer.parseInt(value.trim());
    }
}
