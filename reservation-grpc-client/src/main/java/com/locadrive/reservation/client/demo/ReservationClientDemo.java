package com.locadrive.reservation.client.demo;

import com.locadrive.reservation.client.AvailabilityResult;
import com.locadrive.reservation.client.BlockResult;
import com.locadrive.reservation.client.FlotteClientException;
import com.locadrive.reservation.client.FlotteGrpcClientConfig;
import com.locadrive.reservation.client.ReservationFlotteGrpcClient;

import java.time.Duration;

/**
 * Demonstration A CLI client exercising {@code VerifierDisponibilite} and {@code BloquerVehicule}.
 */
public final class ReservationClientDemo {

    private ReservationClientDemo() {
    }

    public static void main(String[] args) {
        FlotteGrpcClientConfig envConfig = FlotteGrpcClientConfig.fromEnvironment();
        String host = System.getProperty("flotte.host", envConfig.host());
        int port = Integer.getInteger("flotte.port", envConfig.port());
        String vehiculeId = System.getProperty("flotte.vehicle", "VH-101");

        if (args != null) {
            for (String arg : args) {
                if (arg.startsWith("--host=")) {
                    host = arg.substring("--host=".length());
                } else if (arg.startsWith("--port=")) {
                    port = Integer.parseInt(arg.substring("--port=".length()));
                } else if (arg.startsWith("--vehicle=")) {
                    vehiculeId = arg.substring("--vehicle=".length());
                }
            }
        }

        String debut1 = "2026-12-20";
        String fin1 = "2026-12-23";
        String reservationId1 = "RES-DEMO-001";

        String debutOverlap = "2026-12-21";
        String finOverlap = "2026-12-24";
        String reservationIdOverlap = "RES-DEMO-002";

        FlotteGrpcClientConfig config = FlotteGrpcClientConfig.of(host, port, Duration.ofSeconds(5));
        System.out.printf("=== Demonstration A : Reservation gRPC Client (%s:%d) ===%n", host, port);

        try (ReservationFlotteGrpcClient client = new ReservationFlotteGrpcClient(config)) {
            // 1. Verifier disponibilite initiale
            AvailabilityResult avail1 = client.verifierDisponibilite(vehiculeId, debut1, fin1);
            System.out.printf("1) VerifierDisponibilite(%s, %s -> %s) => disponible=%s | %s%n",
                    avail1.vehiculeId(), debut1, fin1, avail1.disponible(), avail1.message());

            // 2. Bloquer vehicule
            BlockResult block1 = client.bloquerVehicule(vehiculeId, debut1, fin1, reservationId1);
            System.out.printf("2) BloquerVehicule(%s, %s) => success=%s | %s%n",
                    vehiculeId, reservationId1, block1.success(), block1.message());

            // 3. Replay idempotent avec le meme reservationId
            BlockResult idempotent = client.bloquerVehicule(vehiculeId, debut1, fin1, reservationId1);
            System.out.printf("3) Replay idempotent BloquerVehicule(%s, %s) => success=%s | %s%n",
                    vehiculeId, reservationId1, idempotent.success(), idempotent.message());

            // 4. Verifier disponibilite sur periode chevauchante
            AvailabilityResult availOverlap = client.verifierDisponibilite(vehiculeId, debutOverlap, finOverlap);
            System.out.printf("4) VerifierDisponibilite chevauchante(%s, %s -> %s) => disponible=%s | %s%n",
                    availOverlap.vehiculeId(), debutOverlap, finOverlap,
                    availOverlap.disponible(), availOverlap.message());

            // 5. Tenter un blocage chevauchant (doit etre rejete avec FAILED_PRECONDITION)
            try {
                client.bloquerVehicule(vehiculeId, debutOverlap, finOverlap, reservationIdOverlap);
                System.err.println("ERREUR : le blocage chevauchant aurait du etre rejete !");
                System.exit(1);
            } catch (FlotteClientException ex) {
                System.out.printf("5) Rejet attendu du blocage chevauchant (%s) => type=%s, status=%s | %s%n",
                        reservationIdOverlap, ex.getErrorType(), ex.getGrpcStatusCode(), ex.getMessage());
            }
        }
        System.out.println("=== Fin Demonstration A ===");
    }
}
