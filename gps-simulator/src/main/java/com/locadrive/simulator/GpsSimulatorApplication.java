package com.locadrive.simulator;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * CLI entrypoint for the software GPS simulator.
 * Supports simulating one or multiple vehicles with configurable count, interval, starting coordinates,
 * or replaying a GPX track via {@code GPS_GPX_FILE} / {@code --gpx=}.
 */
public final class GpsSimulatorApplication {

    private GpsSimulatorApplication() {
    }

    public static void main(String[] args) throws Exception {
        ResolvedOptions options = resolveOptions(args, System.getenv());
        String host = options.host();
        int port = options.port();
        List<VehicleSimulationConfig> configs = buildConfigs(options);

        System.out.printf("Demarrage du simulateur GPS -> %s:%d | vehicules=%s | mode=%s | intervalle=%dms%n",
                host,
                port,
                options.vehicleIds(),
                options.gpxFile().isBlank() ? "synthetique (" + options.count() + " mesures)" : "GPX (" + options.gpxFile() + ")",
                options.intervalMs());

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

    record ResolvedOptions(
            String host,
            int port,
            List<String> vehicleIds,
            int count,
            long intervalMs,
            double startLat,
            double startLon,
            double baseSpeed,
            String gpxFile) {
    }

    static ResolvedOptions resolveOptions(String[] args, Map<String, String> env) {
        String host = firstNonBlank(
                System.getProperty("flotte.host"),
                env.get("FLOTTE_HOST"),
                "localhost");
        int port = Integer.parseInt(firstNonBlank(
                System.getProperty("flotte.port"),
                env.get("FLOTTE_PORT"),
                "9090"));
        String vehiclesRaw = firstNonBlank(
                System.getProperty("gps.vehicles"),
                env.get("GPS_VEHICLES"),
                "VH-102");
        int count = Integer.parseInt(firstNonBlank(
                System.getProperty("gps.count"),
                env.get("GPS_COUNT"),
                String.valueOf(VehicleSimulationConfig.DEFAULT_MEASUREMENT_COUNT)));
        long intervalMs = Long.parseLong(firstNonBlank(
                System.getProperty("gps.interval"),
                env.get("GPS_INTERVAL_MS"),
                String.valueOf(VehicleSimulationConfig.DEFAULT_INTERVAL.toMillis())));
        double startLat = Double.parseDouble(firstNonBlank(
                System.getProperty("gps.lat"),
                env.get("GPS_LAT"),
                String.valueOf(VehicleSimulationConfig.DEFAULT_START_LATITUDE)));
        double startLon = Double.parseDouble(firstNonBlank(
                System.getProperty("gps.lon"),
                env.get("GPS_LON"),
                String.valueOf(VehicleSimulationConfig.DEFAULT_START_LONGITUDE)));
        double baseSpeed = Double.parseDouble(firstNonBlank(
                System.getProperty("gps.speed"),
                env.get("GPS_SPEED"),
                String.valueOf(VehicleSimulationConfig.DEFAULT_BASE_SPEED_KMH)));
        String gpxFile = firstNonBlank(
                System.getProperty("gps.gpx"),
                env.get("GPS_GPX_FILE"),
                "");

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
                } else if (arg.startsWith("--gpx=")) {
                    gpxFile = arg.substring("--gpx=".length()).trim();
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
        return new ResolvedOptions(host, port, vehicleIds, count, intervalMs, startLat, startLon, baseSpeed, gpxFile);
    }

    static List<VehicleSimulationConfig> buildConfigs(ResolvedOptions options) throws Exception {
        Duration interval = Duration.ofMillis(options.intervalMs());
        List<VehicleSimulationConfig> configs = new ArrayList<>(options.vehicleIds().size());
        if (!options.gpxFile().isBlank()) {
            List<GpxRouteReader.GpxPoint> gpxPoints = GpxRouteReader.readTrackPoints(Path.of(options.gpxFile()));
            for (String vehicleId : options.vehicleIds()) {
                configs.add(VehicleSimulationConfig.forGpxRoute(vehicleId, interval, gpxPoints));
            }
            return configs;
        }

        for (int i = 0; i < options.vehicleIds().size(); i++) {
            double latOffset = i * 0.015;
            double lonOffset = i * 0.015;
            configs.add(new VehicleSimulationConfig(
                    options.vehicleIds().get(i),
                    options.count(),
                    interval,
                    options.startLat() + latOffset,
                    options.startLon() + lonOffset,
                    options.baseSpeed() + (i * 5.0),
                    VehicleSimulationConfig.DEFAULT_LAT_STEP,
                    VehicleSimulationConfig.DEFAULT_LON_STEP));
        }
        return configs;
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
