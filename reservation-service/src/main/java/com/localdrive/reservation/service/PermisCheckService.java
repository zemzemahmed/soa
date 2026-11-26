package com.localdrive.reservation.service;

import com.localdrive.reservation.client.PermisClient;
import com.localdrive.reservation.client.PermisFaultException;
import com.localdrive.reservation.client.PermisResult;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;

/**
 * Wraps permis-service with an explicit timeout, retry with exponential backoff and a
 * circuit breaker. Unreachable/open-circuit outcomes are translated to an unavailable
 * result so the caller can apply the pending-verification fallback. SOAP faults are
 * propagated (they are client errors, not outages).
 */
@Service
public class PermisCheckService {

    private static final Logger log = LoggerFactory.getLogger(PermisCheckService.class);
    private static final String INSTANCE = "permis";

    private final PermisClient permisClient;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;
    private final TimeLimiterRegistry timeLimiterRegistry;

    public PermisCheckService(PermisClient permisClient,
                              CircuitBreakerRegistry circuitBreakerRegistry,
                              RetryRegistry retryRegistry,
                              TimeLimiterRegistry timeLimiterRegistry) {
        this.permisClient = permisClient;
        this.circuitBreakerRegistry = circuitBreakerRegistry;
        this.retryRegistry = retryRegistry;
        this.timeLimiterRegistry = timeLimiterRegistry;
    }

    public PermisResult verifier(String numeroPermis, LocalDate dateNaissance) {
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(INSTANCE);
        Retry retry = retryRegistry.retry(INSTANCE);
        TimeLimiter timeLimiter = timeLimiterRegistry.timeLimiter(INSTANCE);

        try {
            return TimeLimiter.decorateFutureSupplier(
                    timeLimiter,
                    () -> CompletableFuture.supplyAsync(() ->
                            retry.executeSupplier(circuitBreaker.decorateSupplier(
                                    () -> permisClient.verifierPermis(numeroPermis, dateNaissance))))
            ).call();
        } catch (Exception ex) {
            Throwable cause = rootCause(ex);
            if (cause instanceof PermisFaultException fault) {
                throw fault;
            }
            log.warn("permis-service unavailable, using pending-verification fallback: {}", cause.toString());
            return PermisResult.unavailable();
        }
    }

    private Throwable rootCause(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }
}
