package com.locadrive.simulator;

/**
 * Summary of a completed GPS simulation run for a vehicle.
 */
public record SimulationResult(
        String vehiculeId,
        boolean success,
        long sentCount,
        long serverReceivedCount,
        String serverMessage,
        double lastLatitude,
        double lastLongitude,
        double lastSpeedKmh,
        double lastKilometrage) {
}
