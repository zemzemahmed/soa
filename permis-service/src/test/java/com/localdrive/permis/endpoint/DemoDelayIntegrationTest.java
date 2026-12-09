package com.localdrive.permis.endpoint;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.ws.test.server.MockWebServiceClient;
import org.springframework.xml.transform.StringSource;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.ws.test.server.RequestCreators.withSoapEnvelope;
import static org.springframework.ws.test.server.ResponseMatchers.noFault;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = "permis.demo.delay-ms=300")
class DemoDelayIntegrationTest {

    @Autowired
    private ApplicationContext applicationContext;

    private MockWebServiceClient client;

    @BeforeEach
    void setUp() {
        client = MockWebServiceClient.createClient(applicationContext);
    }

    @Test
    @DisplayName("VerifierPermis waits at least configured demo delay")
    void verifierPermisRespectsDelay() {
        String xml = """
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                                  xmlns:ws="http://permis.localdrive.com/ws">
                  <soapenv:Body>
                    <ws:VerifierPermis>
                      <ws:numeroPermis>P-OK</ws:numeroPermis>
                      <ws:dateNaissance>2000-01-01</ws:dateNaissance>
                    </ws:VerifierPermis>
                  </soapenv:Body>
                </soapenv:Envelope>
                """;

        long start = System.nanoTime();
        client.sendRequest(withSoapEnvelope(new StringSource(xml))).andExpect(noFault());
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertTrue(elapsedMs >= 250, "Expected delay >= 250ms but was " + elapsedMs + "ms");
    }
}