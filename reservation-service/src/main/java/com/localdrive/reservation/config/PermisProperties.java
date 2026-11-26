package com.localdrive.reservation.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param url       SOAP endpoint of permis-service (PERMIS_URL)
 * @param namespace target namespace used until generated JAXB classes are available
 * @param timeoutMs connect/read timeout applied to the SOAP call
 * @param stub      settings used only by the "stub" profile
 */
@ConfigurationProperties(prefix = "permis")
public record PermisProperties(String url, String namespace, long timeoutMs, Stub stub) {

    public record Stub(long delayMs) {
    }
}
