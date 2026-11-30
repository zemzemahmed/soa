package com.localdrive.permis.endpoint;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests that the WSDL and XSD are served correctly through the SOAP servlet.
 * Uses a real embedded server on a random port (no Docker, no MockMvc).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WsdlXsdAccessTest {

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    @DisplayName("GET /ws/permis.wsdl returns HTTP 200 with WSDL XML content")
    void wsdlAccessible() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/ws/permis.wsdl"))
                .GET().build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("PermisService"), "WSDL should contain PermisService");
        assertTrue(body.contains("VerifierPermis"), "WSDL should contain VerifierPermis");
        assertTrue(body.contains("ObtenirStatutConducteur"), "WSDL should contain ObtenirStatutConducteur");
        assertTrue(body.contains("permis-schema.xsd"), "WSDL should reference permis-schema.xsd");
    }

    @Test
    @DisplayName("GET /ws/permis-schema.xsd returns HTTP 200 with XSD XML content")
    void xsdAccessible() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/ws/permis-schema.xsd"))
                .GET().build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("http://permis.localdrive.com/ws"),
                "XSD should contain the target namespace");
        assertTrue(body.contains("VerifierPermis"), "XSD should contain VerifierPermis");
        assertTrue(body.contains("PermisExpireFault"), "XSD should contain PermisExpireFault");
        assertTrue(body.contains("PermisInconnuFault"), "XSD should contain PermisInconnuFault");
    }
}
