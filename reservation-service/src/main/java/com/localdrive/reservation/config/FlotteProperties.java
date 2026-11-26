package com.localdrive.reservation.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param host        gRPC host of flotte-service (FLOTTE_HOST)
 * @param port        gRPC port of flotte-service (FLOTTE_PORT)
 * @param deadlineMs  deadline applied to every unary call
 * @param serviceName fully qualified gRPC service name
 */
@ConfigurationProperties(prefix = "flotte")
public record FlotteProperties(String host, int port, long deadlineMs, String serviceName) {
}
