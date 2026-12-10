package com.locadrive.reservation.client;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Configuration properties for connecting {@code reservation-service} to {@code flotte-service} over gRPC.
 */
public record FlotteGrpcClientConfig(
        String host,
        int port,
        Duration defaultDeadline,
        Duration shutdownTimeout) {

    public static final String DEFAULT_HOST = "localhost";
    public static final int DEFAULT_PORT = 9090;
    public static final Duration DEFAULT_DEADLINE = Duration.ofSeconds(5);
    public static final Duration DEFAULT_SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);

    public FlotteGrpcClientConfig {
        Objects.requireNonNull(host, "host must not be null");
        if (host.isBlank()) {
            throw new IllegalArgumentException("host must not be blank");
        }
        if (port <= 0 || port > 65535) {
            throw new IllegalArgumentException("port must be between 1 and 65535");
        }
        Objects.requireNonNull(defaultDeadline, "defaultDeadline must not be null");
        if (defaultDeadline.isZero() || defaultDeadline.isNegative()) {
            throw new IllegalArgumentException("defaultDeadline must be positive");
        }
        Objects.requireNonNull(shutdownTimeout, "shutdownTimeout must not be null");
        if (shutdownTimeout.isZero() || shutdownTimeout.isNegative()) {
            throw new IllegalArgumentException("shutdownTimeout must be positive");
        }
    }

    public static FlotteGrpcClientConfig defaults() {
        return new FlotteGrpcClientConfig(DEFAULT_HOST, DEFAULT_PORT, DEFAULT_DEADLINE, DEFAULT_SHUTDOWN_TIMEOUT);
    }

    public static FlotteGrpcClientConfig fromEnvironment() {
        return fromEnvironment(System.getenv());
    }

    public static FlotteGrpcClientConfig fromEnvironment(Map<String, String> env) {
        String host = nonBlankOrDefault(env.get("FLOTTE_HOST"), DEFAULT_HOST);
        String portStr = env.get("FLOTTE_PORT");
        int port = (portStr != null && !portStr.isBlank()) ? Integer.parseInt(portStr.trim()) : DEFAULT_PORT;
        String deadlineMsStr = env.get("FLOTTE_DEADLINE_MS");
        Duration deadline = (deadlineMsStr != null && !deadlineMsStr.isBlank())
                ? Duration.ofMillis(Long.parseLong(deadlineMsStr.trim()))
                : DEFAULT_DEADLINE;
        return new FlotteGrpcClientConfig(host, port, deadline, DEFAULT_SHUTDOWN_TIMEOUT);
    }

    public static FlotteGrpcClientConfig of(String host, int port) {
        return new FlotteGrpcClientConfig(host, port, DEFAULT_DEADLINE, DEFAULT_SHUTDOWN_TIMEOUT);
    }

    public static FlotteGrpcClientConfig of(String host, int port, Duration defaultDeadline) {
        return new FlotteGrpcClientConfig(host, port, defaultDeadline, DEFAULT_SHUTDOWN_TIMEOUT);
    }

    private static String nonBlankOrDefault(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value.trim() : fallback;
    }
}
