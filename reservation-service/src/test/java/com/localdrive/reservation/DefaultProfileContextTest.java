package com.localdrive.reservation;

import com.localdrive.reservation.client.FlotteClient;
import com.localdrive.reservation.client.GrpcFlotteClient;
import com.localdrive.reservation.client.PermisClient;
import com.localdrive.reservation.client.SoapPermisClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the implicit "default" profile wires the real SOAP and gRPC transports.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DefaultProfileContextTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("reservations")
            .withUsername("reservations")
            .withPassword("reservations");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private ApplicationContext context;

    @Test
    void defaultProfileUsesRealTransports() {
        assertThat(context.getBean(PermisClient.class)).isInstanceOf(SoapPermisClient.class);
        assertThat(context.getBean(FlotteClient.class)).isInstanceOf(GrpcFlotteClient.class);
        assertThat(context.getBeansOfType(PermisClient.class)).hasSize(1);
        assertThat(context.getBeansOfType(FlotteClient.class)).hasSize(1);
    }
}
