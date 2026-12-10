package com.locadrive.simulator;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * CLI entrypoint for the software GPS simulator.
 * Supports simulating one or multiple vehicles with configurable count, interval, and starting coordinates.
 */
public final class GpsSimulatorApplication {

    private GpsSimulatorApplication() {
    }

    public static void main(String[] args) {
        String host = firstNonBlank(
                System.getProperty("flotte.host"),
                System.getenv("FLOTTE_HOST"),
                "localhost");
        int port = Integer.parseInt(firstNonBlank(
                System.getProperty("flotte.port"),
                System.getenv("FLOTTE_PORT"),
                "9090"));
        String vehiclesRaw = firstNonBlank(
                System.getProperty("gps.vehicles"),
                System.getenv("GPS_VEHICLES"),
                "VH-102");
        int count = Integer.parseInt(firstNonBlank(
                System.getProperty("gps.count"),
                System.getenv("GPS_COUNT"),
                String.valueOf(VehicleSimulationConfig.DEFAULT_MEASUREMENT_COUNT)));
        long intervalMs = Long.parseLong(firstNonBlank(
                System.getProperty("gps.interval"),
                System.getenv("GPS_INTERVAL_MS"),
                String.valueOf(VehicleSimulationConfig.DEFAULT_INTERVAL.toMillis())));
        double startLat = Double.parseDouble(firstNonBlank(
                System.getProperty("gps.lat"),
                System.getenv("GPS_LAT"),
                String.valueOf(VehicleSimulationConfig.DEFAULT_START_LATITUDE)));
        double startLon = Double.parseDouble(firstNonBlank(
                System.getProperty("gps.lon"),
                System.getenv("GPS_LON"),
                String.valueOf(VehicleSimulationConfig.DEFAULT_START_LONGITUDE)));
        double baseSpeed = Double.parseDouble(firstNonBlank(
                System.getProperty("gps.speed"),
                System.getenv("GPS_SPEED"),
                String.valueOf(VehicleSimulationConfig.DEFAULT_BASE_SPEED_KMH)));

        if (args != null) {
            for (String arg : args) {
                if (arg.startsWith("--host=")) {
                    host = arg.substring("--host=".length());
                } else if (arg.startsWith("--port=")) {
                    port = Integer.parseInt(arg.substring("--port=".length()));
                } else if (arg.startsWith("--vehicles=")) {
                    vehiclesRaw = arg.substring("--vehicles=".length());
                } else if (arg.startsWith("--vehicle=")) {
                    vehiclesRaw = arg.substring("--vehicle=".length());
                } else if (arg.startsWith("--count=")) {
                    count = Integer.parseInt(arg.substring("--count=".length()));
                } else if (arg.startsWith("--interval=")) {
                    intervalMs = Long.parseLong(arg.substring("--interval=".length()));
                } else if (arg.startsWith("--lat=")) {
                    startLat = Double.parseDouble(arg.substring("--lat=".length()));
                } else if (arg.startsWith("--lon=")) {
                    startLon = Double.parseDouble(arg.substring("--lon=".length()));
                } else if (arg.startsWith("--speed=")) {
                    baseSpeed = Double.parseDouble(arg.substring("--speed=".length()));
                } else if (!arg.startsWith("--")) {
                    vehiclesRaw = arg;
                }
            }
        }

        List<String> vehicleIds = Arrays.stream(vehiclesRaw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        if (vehicleIds.isEmpty()) {
            throw new IllegalArgumentException("At least one vehicle ID must be specified");
        }

        List<VehicleSimulationConfig> configs = new ArrayList<>(vehicleIds.size());
        for (int i = 0; i < vehicleIds.size(); i++) {
            double latOffset = i * 0.015;
            double lonOffset = i * 0.015;
            configs.add(new VehicleSimulationConfig(
                    vehicleIds.get(i),
                    count,
                    Duration.ofMillis(intervalMs),
                    startLat + latOffset,
                    startLon + lonOffset,
                    baseSpeed + (i * 5.0),
                    VehicleSimulationConfig.DEFAULT_LAT_STEP,
                    VehicleSimulationConfig.DEFAULT_LON_STEP));
        }

        System.out.printf("Demarrage du simulateur GPS -> %s:%d | vehicules=%s | mesures=%d | intervalle=%dms%n",
                host, port, vehicleIds, count, intervalMs);

        try (GpsSimulator simulator = new GpsSimulator(host, port)) {
            List<SimulationResult> results = simulator.simulateVehicles(configs);
            System.out.println("=== Resume simulation GPS ===");
            for (SimulationResult result : results) {
                System.out.printf("  - %s : success=%s, envoyees=%d, recuesServeur=%d, km=%.3f km, dernierePosition=(%.6f, %.6f)%n",
                        result.vehiculeId(),
                        result.success(),
                        result.sentCount(),
                        result.serverReceivedCount(),
                        result.lastKilometrage(),
                        result.lastLatitude(),
                        result.lastLongitude());
            }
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
}
