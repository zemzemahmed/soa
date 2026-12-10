package com.locadrive.simulator;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Configuration for simulating GPS telemetry of a single vehicle, either synthetically or by GPX replay.
 */
public record VehicleSimulationConfig(
        String vehiculeId,
        int measurementCount,
        Duration interval,
        double startLatitude,
        double startLongitude,
        double baseSpeedKmh,
        double latitudeStep,
        double longitudeStep,
        double initialKilometrage,
        List<GpxRouteReader.GpxPoint> gpxRoute) {

    public static final int DEFAULT_MEASUREMENT_COUNT = 15;
    public static final Duration DEFAULT_INTERVAL = Duration.ofSeconds(1);
    public static final double DEFAULT_START_LATITUDE = 35.6781;
    public static final double DEFAULT_START_LONGITUDE = 10.0963;
    public static final double DEFAULT_BASE_SPEED_KMH = 52.0;
    public static final double DEFAULT_LAT_STEP = 0.0002;
    public static final double DEFAULT_LON_STEP = 0.0003;
    public static final double DEFAULT_INITIAL_KILOMETRAGE = 0.0;

    public VehicleSimulationConfig {
        Objects.requireNonNull(vehiculeId, "vehiculeId must not be null");
        if (vehiculeId.isBlank()) {
            throw new IllegalArgumentException("vehiculeId must not be blank");
        }
        if (measurementCount < 1) {
            throw new IllegalArgumentException("measurementCount must be >= 1");
        }
        Objects.requireNonNull(interval, "interval must not be null");
        if (interval.isNegative()) {
            throw new IllegalArgumentException("interval must not be negative");
        }
        if (!Double.isFinite(startLatitude) || startLatitude < -90.0 || startLatitude > 90.0) {
            throw new IllegalArgumentException("startLatitude must be between -90 and 90");
        }
        if (!Double.isFinite(startLongitude) || startLongitude < -180.0 || startLongitude > 180.0) {
            throw new IllegalArgumentException("startLongitude must be between -180 and 180");
        }
        if (!Double.isFinite(baseSpeedKmh) || baseSpeedKmh < 0.0 || baseSpeedKmh > 350.0) {
            throw new IllegalArgumentException("baseSpeedKmh must be between 0 and 350");
        }
        if (!Double.isFinite(initialKilometrage) || initialKilometrage < 0.0) {
            throw new IllegalArgumentException("initialKilometrage must be >= 0");
        }
        gpxRoute = (gpxRoute == null || gpxRoute.isEmpty()) ? List.of() : List.copyOf(gpxRoute);
    }

    public VehicleSimulationConfig(
            String vehiculeId,
            int measurementCount,
            Duration interval,
            double startLatitude,
            double startLongitude,
            double baseSpeedKmh,
            double latitudeStep,
            double longitudeStep) {
        this(
                vehiculeId,
                measurementCount,
                interval,
                startLatitude,
                startLongitude,
                baseSpeedKmh,
                latitudeStep,
                longitudeStep,
                DEFAULT_INITIAL_KILOMETRAGE,
                List.of());
    }

    public VehicleSimulationConfig(
            String vehiculeId,
            int measurementCount,
            Duration interval,
            double startLatitude,
            double startLongitude,
            double baseSpeedKmh,
            double latitudeStep,
            double longitudeStep,
            double initialKilometrage) {
        this(
                vehiculeId,
                measurementCount,
                interval,
                startLatitude,
                startLongitude,
                baseSpeedKmh,
                latitudeStep,
                longitudeStep,
                initialKilometrage,
                List.of());
    }

    public boolean hasGpxRoute() {
        return !gpxRoute.isEmpty();
    }

    public static VehicleSimulationConfig forGpxRoute(
            String vehiculeId,
            Duration interval,
            List<GpxRouteReader.GpxPoint> gpxRoute) {
        return forGpxRoute(vehiculeId, interval, gpxRoute, DEFAULT_INITIAL_KILOMETRAGE);
    }

    public static VehicleSimulationConfig forGpxRoute(
            String vehiculeId,
            Duration interval,
            List<GpxRouteReader.GpxPoint> gpxRoute,
            double initialKilometrage) {
        Objects.requireNonNull(gpxRoute, "gpxRoute must not be null");
        if (gpxRoute.isEmpty()) {
            throw new IllegalArgumentException("gpxRoute must contain at least one trackpoint");
        }
        GpxRouteReader.GpxPoint first = gpxRoute.getFirst();
        return new VehicleSimulationConfig(
                vehiculeId,
                gpxRoute.size(),
                interval,
                first.latitude(),
                first.longitude(),
                DEFAULT_BASE_SPEED_KMH,
                0.0,
                0.0,
                initialKilometrage,
                gpxRoute);
    }

    public static VehicleSimulationConfig defaultsFor(String vehiculeId) {
        return new VehicleSimulationConfig(
                vehiculeId,
                DEFAULT_MEASUREMENT_COUNT,
                DEFAULT_INTERVAL,
                DEFAULT_START_LATITUDE,
                DEFAULT_START_LONGITUDE,
                DEFAULT_BASE_SPEED_KMH,
                DEFAULT_LAT_STEP,
                DEFAULT_LON_STEP,
                DEFAULT_INITIAL_KILOMETRAGE,
                List.of());
    }
}
