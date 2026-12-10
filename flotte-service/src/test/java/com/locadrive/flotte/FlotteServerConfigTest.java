package com.locadrive.flotte;

import com.locadrive.flotte.server.FlotteGrpcServer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
