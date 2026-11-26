package com.localdrive.reservation.service;

import com.localdrive.reservation.client.PermisClient;
import com.localdrive.reservation.client.PermisExpireFaultException;
import com.localdrive.reservation.client.PermisFaultException;
import com.localdrive.reservation.client.PermisResult;
import com.localdrive.reservation.client.PermisUnavailableException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PermisCheckServiceTest {

    private static final LocalDate DOB = LocalDate.of(1990, 1, 1);

    @Mock
    private PermisClient permisClient;

    private PermisCheckService service;

    @BeforeEach
    void setUp() {
        CircuitBreakerRegistry circuitBreakers = CircuitBreakerRegistry.of(
                CircuitBreakerConfig.custom()
                        .slidingWindowSize(10)
                        .minimumNumberOfCalls(2)
                        .failureRateThreshold(50)
                        .waitDurationInOpenState(Duration.ofMillis(100))
                        .build());
        RetryRegistry retries = RetryRegistry.of(RetryConfig.custom()
                .maxAttempts(2)
                .waitDuration(Duration.ZERO)
                .retryExceptions(PermisUnavailableException.class)
                .ignoreExceptions(PermisFaultException.class)
                .build());
        TimeLimiterRegistry timeLimiters = TimeLimiterRegistry.of(TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofMillis(400))
                .cancelRunningFuture(true)
                .build());
        service = new PermisCheckService(permisClient, circuitBreakers, retries, timeLimiters);
    }

    @Test
    void validPermitIsReturnedWithoutRetry() {
        when(permisClient.verifierPermis("OK", DOB)).thenReturn(PermisResult.accepted());

        PermisResult result = service.verifier("OK", DOB);

        assertThat(result.verifie()).isTrue();
        assertThat(result.valide()).isTrue();
        verify(permisClient, times(1)).verifierPermis("OK", DOB);
    }

    @Test
    void transportFailureIsRetriedThenFallsBack() {
        doThrow(new PermisUnavailableException("down"))
                .when(permisClient).verifierPermis(any(), any());

        PermisResult result = service.verifier("DOWN", DOB);

        assertThat(result.verifie()).isFalse();
        assertThat(result.valide()).isFalse();
        verify(permisClient, times(2)).verifierPermis(any(), any());
    }

    @Test
    void soapFaultIsNotRetriedAndIsPropagated() {
        doThrow(new PermisExpireFaultException("expired"))
                .when(permisClient).verifierPermis(any(), any());

        assertThatThrownBy(() -> service.verifier("EXPIRED", DOB))
                .isInstanceOf(PermisExpireFaultException.class)
                .hasMessageContaining("expired");

        verify(permisClient, times(1)).verifierPermis(any(), any());
    }

    @Test
    void timeoutFallsBack() {
        when(permisClient.verifierPermis(any(), any())).thenAnswer(invocation -> {
            Thread.sleep(800);
            return PermisResult.accepted();
        });

        PermisResult result = service.verifier("SLOW", DOB);

        assertThat(result.verifie()).isFalse();
        verify(permisClient, atLeast(1)).verifierPermis(any(), any());
    }
}
