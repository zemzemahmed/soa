package com.localdrive.permis.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

@Component
public class DemoDelay {

    private static final Logger log = LoggerFactory.getLogger(DemoDelay.class);

    private final long delayMs;

    public DemoDelay(@Value("${permis.demo.delay-ms:0}") String delayMs) {
        this.delayMs = (delayMs == null || delayMs.isBlank()) ? 0L : Long.parseLong(delayMs.trim());
    }

    @PostConstruct
    void logIfActive() {
        if (delayMs > 0) {
            log.info("Demo delay active: {} ms before each SOAP response", delayMs);
        }
    }

    public void apply() {
        if (delayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during demo delay", e);
        }
    }

    public long getDelayMs() {
        return delayMs;
    }
}