package com.localdrive.permis.endpoint;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.ws.test.server.MockWebServiceClient;
import org.springframework.xml.transform.StringSource;

import javax.xml.transform.Source;

import static org.springframework.ws.test.server.RequestCreators.withSoapEnvelope;
import static org.springframework.ws.test.server.ResponseMatchers.*;

/**
 * Integration tests for PermisEndpoint using MockWebServiceClient over H2.
 * <p>
 * Uses the "test" profile which forces H2 in-memory database and a separate
 * Flyway migration folder so that production PostgreSQL is never touched.
 */
@SpringBootTest
@ActiveProfiles("test")
class PermisEndpointIntegrationTest {

    private static final String NS = "http://permis.localdrive.com/ws";

    @Autowired
    private ApplicationContext applicationContext;

    private MockWebServiceClient client;

    @BeforeEach
    void setUp() {
        client = MockWebServiceClient.createClient(applicationContext);
    }

    // ========================================================================
    // Helper: build a SOAP envelope for VerifierPermis
    // ========================================================================
    private Source verifierPermisEnvelope(String numeroPermis, String dateNaissance) {
        String xml = """
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                                  xmlns:ws="http://permis.localdrive.com/ws">
                  <soapenv:Body>
                    <ws:VerifierPermis>
                      <ws:numeroPermis>%s</ws:numeroPermis>
                      <ws:dateNaissance>%s</ws:dateNaissance>
                    </ws:VerifierPermis>
                  </soapenv:Body>
                </soapenv:Envelope>
                """.formatted(numeroPermis, dateNaissance);
        return new StringSource(xml);
    }

    // ========================================================================
    // Helper: build a SOAP envelope for ObtenirStatutConducteur
    // ========================================================================
    private Source obtenirStatutEnvelope(String numeroPermis) {
        String xml = """
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                                  xmlns:ws="http://permis.localdrive.com/ws">
                  <soapenv:Body>
                    <ws:ObtenirStatutConducteur>
                      <ws:numeroPermis>%s</ws:numeroPermis>
                    </ws:ObtenirStatutConducteur>
                  </soapenv:Body>
                </soapenv:Envelope>
                """.formatted(numeroPermis);
        return new StringSource(xml);
    }

    // ========================================================================
    // VerifierPermis
    // ========================================================================
    @Nested
    @DisplayName("VerifierPermis")
    class VerifierPermisTests {

        @Test
        @DisplayName("P-OK with correct DOB → valide=true, categorie=B, dateExpiration=2035-12-31")
        void valide() throws Exception {
            client.sendRequest(withSoapEnvelope(verifierPermisEnvelope("P-OK", "2000-01-01")))
                    .andExpect(noFault())
                    .andExpect(xpath("//*[local-name()='valide']").evaluatesTo("true"))
                    .andExpect(xpath("//*[local-name()='categorie']").evaluatesTo("B"))
                    .andExpect(xpath("//*[local-name()='dateExpiration']").evaluatesTo("2035-12-31"));
        }

        @Test
        @DisplayName("P-SUSPENDU with correct DOB → valide=false, categorie=B")
        void suspendu() throws Exception {
            client.sendRequest(withSoapEnvelope(verifierPermisEnvelope("P-SUSPENDU", "2000-01-01")))
                    .andExpect(noFault())
                    .andExpect(xpath("//*[local-name()='valide']").evaluatesTo("false"))
                    .andExpect(xpath("//*[local-name()='categorie']").evaluatesTo("B"))
                    .andExpect(xpath("//*[local-name()='dateExpiration']").evaluatesTo("2035-12-31"));
        }

        @Test
        @DisplayName("P-EXPIRE with correct DOB → SOAP Fault Client + PermisExpireFault in detail")
        void expire() throws Exception {
            client.sendRequest(withSoapEnvelope(verifierPermisEnvelope("P-EXPIRE", "2000-01-01")))
                    .andExpect(clientOrSenderFault())
                    // faultcode contains "Client"
                    .andExpect(xpath("//*[local-name()='faultcode']")
                            .evaluatesTo("SOAP-ENV:Client"))
                    // detail element: PermisExpireFault in correct namespace
                    .andExpect(xpath("//*[local-name()='detail']/*[local-name()='PermisExpireFault' "
                            + "and namespace-uri()='" + NS + "']").exists())
                    .andExpect(xpath("//*[local-name()='PermisExpireFault']"
                            + "/*[local-name()='numeroPermis']").evaluatesTo("P-EXPIRE"))
                    .andExpect(xpath("//*[local-name()='PermisExpireFault']"
                            + "/*[local-name()='message']").exists());
        }

        @Test
        @DisplayName("P-INCONNU → SOAP Fault Client + PermisInconnuFault in detail")
        void inconnu() throws Exception {
            client.sendRequest(withSoapEnvelope(verifierPermisEnvelope("P-INCONNU", "2000-01-01")))
                    .andExpect(clientOrSenderFault())
                    .andExpect(xpath("//*[local-name()='faultcode']")
                            .evaluatesTo("SOAP-ENV:Client"))
                    .andExpect(xpath("//*[local-name()='detail']/*[local-name()='PermisInconnuFault' "
                            + "and namespace-uri()='" + NS + "']").exists())
                    .andExpect(xpath("//*[local-name()='PermisInconnuFault']"
                            + "/*[local-name()='numeroPermis']").evaluatesTo("P-INCONNU"))
                    .andExpect(xpath("//*[local-name()='PermisInconnuFault']"
                            + "/*[local-name()='message']").exists());
        }

        @Test
        @DisplayName("P-OK with wrong DOB → SOAP Fault Client + PermisInconnuFault")
        void mauvaiseDateNaissance() throws Exception {
            client.sendRequest(withSoapEnvelope(verifierPermisEnvelope("P-OK", "1999-01-01")))
                    .andExpect(clientOrSenderFault())
                    .andExpect(xpath("//*[local-name()='faultcode']")
                            .evaluatesTo("SOAP-ENV:Client"))
                    .andExpect(xpath("//*[local-name()='detail']/*[local-name()='PermisInconnuFault' "
                            + "and namespace-uri()='" + NS + "']").exists())
                    .andExpect(xpath("//*[local-name()='PermisInconnuFault']"
                            + "/*[local-name()='numeroPermis']").evaluatesTo("P-OK"));
        }
        @Test
        @DisplayName("Malformed dateNaissance -> SOAP Client fault, no NPE")
        void malformedDate() throws Exception {
            client.sendRequest(withSoapEnvelope(verifierPermisEnvelope("P-OK", "not-a-date")))
                    .andExpect(clientOrSenderFault())
                    .andExpect(xpath("//*[local-name()='faultcode']").evaluatesTo("SOAP-ENV:Client"))
                    .andExpect(xpath("//*[local-name()='faultstring']").evaluatesTo(
                            "dateNaissance invalide : format attendu yyyy-MM-dd"));
        }

        @Test
        @DisplayName("Missing dateNaissance -> SOAP Client fault, no NPE")
        void missingDate() throws Exception {
            String xml = """
                    <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                                      xmlns:ws="http://permis.localdrive.com/ws">
                      <soapenv:Body>
                        <ws:VerifierPermis>
                          <ws:numeroPermis>P-OK</ws:numeroPermis>
                        </ws:VerifierPermis>
                      </soapenv:Body>
                    </soapenv:Envelope>
                    """;
            client.sendRequest(withSoapEnvelope(new StringSource(xml)))
                    .andExpect(clientOrSenderFault())
                    .andExpect(xpath("//*[local-name()='faultcode']").evaluatesTo("SOAP-ENV:Client"))
                    .andExpect(xpath("//*[local-name()='faultstring']").evaluatesTo(
                            "dateNaissance invalide : format attendu yyyy-MM-dd"));
        }

        @Test
        @DisplayName("Missing numeroPermis -> SOAP Client fault, no NPE")
        void missingNumeroPermis() throws Exception {
            String xml = """
                    <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                                      xmlns:ws="http://permis.localdrive.com/ws">
                      <soapenv:Body>
                        <ws:VerifierPermis>
                          <ws:dateNaissance>2000-01-01</ws:dateNaissance>
                        </ws:VerifierPermis>
                      </soapenv:Body>
                    </soapenv:Envelope>
                    """;
            client.sendRequest(withSoapEnvelope(new StringSource(xml)))
                    .andExpect(clientOrSenderFault())
                    .andExpect(xpath("//*[local-name()='faultcode']").evaluatesTo("SOAP-ENV:Client"))
                    .andExpect(xpath("//*[local-name()='faultstring']").evaluatesTo("numeroPermis obligatoire"));
        }

        @Test
        @DisplayName("Blank numeroPermis -> SOAP Client fault, no NPE")
        void blankNumeroPermis() throws Exception {
            client.sendRequest(withSoapEnvelope(verifierPermisEnvelope("   ", "2000-01-01")))
                    .andExpect(clientOrSenderFault())
                    .andExpect(xpath("//*[local-name()='faultcode']").evaluatesTo("SOAP-ENV:Client"))
                    .andExpect(xpath("//*[local-name()='faultstring']").evaluatesTo("numeroPermis obligatoire"));
        }
    }

    // ========================================================================
    // ObtenirStatutConducteur
    // ========================================================================
    @Nested
    @DisplayName("ObtenirStatutConducteur")
    class ObtenirStatutConducteurTests {

        @Test
        @DisplayName("P-SUSPENDU → 12 points, 1 suspension 'Excès de vitesse'")
        void succes() throws Exception {
            client.sendRequest(withSoapEnvelope(obtenirStatutEnvelope("P-SUSPENDU")))
                    .andExpect(noFault())
                    .andExpect(xpath("//*[local-name()='pointsRestants']").evaluatesTo("12"))
                    .andExpect(xpath("//*[local-name()='suspension']"
                            + "/*[local-name()='motif']").evaluatesTo("Excès de vitesse"))
                    .andExpect(xpath("//*[local-name()='suspension']"
                            + "/*[local-name()='dateDebut']").evaluatesTo("2024-01-01"));
        }

        @Test
        @DisplayName("P-INCONNU → SOAP Fault Client + PermisInconnuFault")
        void inconnu() throws Exception {
            client.sendRequest(withSoapEnvelope(obtenirStatutEnvelope("P-INCONNU")))
                    .andExpect(clientOrSenderFault())
                    .andExpect(xpath("//*[local-name()='faultcode']")
                            .evaluatesTo("SOAP-ENV:Client"))
                    .andExpect(xpath("//*[local-name()='detail']/*[local-name()='PermisInconnuFault' "
                            + "and namespace-uri()='" + NS + "']").exists())
                    .andExpect(xpath("//*[local-name()='PermisInconnuFault']"
                            + "/*[local-name()='numeroPermis']").evaluatesTo("P-INCONNU"));
        }
        @Test
        @DisplayName("Blank numeroPermis -> SOAP Client fault")
        void blankNumeroPermis() throws Exception {
            client.sendRequest(withSoapEnvelope(obtenirStatutEnvelope("  ")))
                    .andExpect(clientOrSenderFault())
                    .andExpect(xpath("//*[local-name()='faultcode']").evaluatesTo("SOAP-ENV:Client"))
                    .andExpect(xpath("//*[local-name()='faultstring']").evaluatesTo("numeroPermis obligatoire"));
        }
    }
}
