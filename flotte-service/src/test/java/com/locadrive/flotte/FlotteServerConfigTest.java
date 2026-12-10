package com.locadrive.flotte;

import com.locadrive.flotte.repository.FlotteDataSourceFactory;
import com.locadrive.flotte.repository.InMemoryReservationBlockRepository;
import com.locadrive.flotte.repository.InMemoryVehicleRepository;
import com.locadrive.flotte.server.FlotteGrpcServer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlotteServerConfigTest {

    @Test
    void shouldDefaultToWildcardBindHostAndPort9090() {
        assertEquals("0.0.0.0", FlotteServerApplication.resolveBindHost(new String[0], Map.of()));
        assertEquals(9090, FlotteServerApplication.resolvePort(new String[0], Map.of()));
    }

    @Test
    void shouldResolvePortFromFlottePortAndFlotteGrpcPortEnvironmentVariables() {
        assertEquals(9091, FlotteServerApplication.resolvePort(new String[0], Map.of("FLOTTE_PORT", "9091")));
        assertEquals(9092, FlotteServerApplication.resolvePort(new String[0], Map.of("FLOTTE_GRPC_PORT", "9092")));
        assertEquals(9093, FlotteServerApplication.resolvePort(
                new String[]{"--port=9093"}, Map.of("FLOTTE_PORT", "9091")));
    }

    @Test
    void shouldBindExplicitlyToWildcardAddress() throws Exception {
        try (FlotteGrpcServer server = new FlotteGrpcServer("0.0.0.0", 0)) {
            server.start();
            assertEquals("0.0.0.0", server.getBindHost());
            assertTrue(server.getPort() > 0);
        }
    }

    @Test
    void shouldFallbackToInMemoryRepositoriesWhenDbUrlIsUnsetOrBlank() {
        assertNull(FlotteDataSourceFactory.resolveDbUrl(Map.of()));
        assertNull(FlotteDataSourceFactory.resolveDbUrl(Map.of("DB_URL", "   ")));
        assertEquals(FlotteDataSourceFactory.DEFAULT_DB_USER, FlotteDataSourceFactory.resolveDbUser(Map.of()));
        assertEquals(FlotteDataSourceFactory.DEFAULT_DB_PASSWORD, FlotteDataSourceFactory.resolveDbPassword(Map.of()));

        try (FlotteGrpcServer server = FlotteGrpcServer.createConfigured("127.0.0.1", 0, Map.of())) {
            assertInstanceOf(InMemoryVehicleRepository.class, server.getVehicleRepository());
            assertInstanceOf(InMemoryReservationBlockRepository.class, server.getReservationBlockRepository());
        }
    }
}
