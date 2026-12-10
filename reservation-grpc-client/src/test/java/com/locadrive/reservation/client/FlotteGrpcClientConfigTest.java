package com.locadrive.reservation.client;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FlotteGrpcClientConfigTest {

    @Test
    void shouldLoadHostPortAndDeadlineFromEnvironment() {
        FlotteGrpcClientConfig config = FlotteGrpcClientConfig.fromEnvironment(Map.of(
                "FLOTTE_HOST", "flotte-service",
                "FLOTTE_PORT", "9095",
                "FLOTTE_DEADLINE_MS", "2000"));

        assertEquals("flotte-service", config.host());
        assertEquals(9095, config.port());
        assertEquals(Duration.ofMillis(2000), config.defaultDeadline());
    }

    @Test
    void shouldFallbackToDefaultsWhenEnvironmentIsBlank() {
        FlotteGrpcClientConfig config = FlotteGrpcClientConfig.fromEnvironment(Map.of("FLOTTE_HOST", " "));
        assertEquals("localhost", config.host());
        assertEquals(9090, config.port());
        assertEquals(Duration.ofSeconds(5), config.defaultDeadline());
    }
}
