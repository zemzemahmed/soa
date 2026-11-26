package com.localdrive.reservation.client;

import com.localdrive.reservation.config.PermisProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.ws.WebServiceMessage;
import org.springframework.ws.client.core.WebServiceMessageExtractor;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.soap.SoapFaultDetail;
import org.springframework.ws.soap.SoapFaultDetailElement;
import org.springframework.ws.soap.SoapMessage;
import org.springframework.ws.soap.client.SoapFaultClientException;

import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.stream.StreamSource;
import java.io.StringReader;
import java.time.LocalDate;
import java.util.Iterator;

/**
 * Real permis-service transport, active for every profile except "stub".
 *
 * <p>The JAXB/generated classes will be switched in when permis.xsd/WSDL is supplied by the
 * permis-service team. Until then this client uses a small DOM-based mapping so the service
 * remains buildable and testable without the contract artifacts. Element names are driven by
 * {@code permis.namespace}.</p>
 */
@Component
@Profile("!stub")
public class SoapPermisClient implements PermisClient {

    private static final Logger log = LoggerFactory.getLogger(SoapPermisClient.class);

    private final WebServiceTemplate webServiceTemplate;
    private final PermisProperties properties;

    public SoapPermisClient(WebServiceTemplate webServiceTemplate, PermisProperties properties) {
        this.webServiceTemplate = webServiceTemplate;
        this.properties = properties;
    }

    @Override
    public PermisResult verifierPermis(String numero, LocalDate dateNaissance) {
        String namespace = properties.namespace();
        String soapAction = "VerifierPermis";
        String payload = """
                <ns:VerifierPermis xmlns:ns="%s">
                  <ns:numeroPermis>%s</ns:numeroPermis>
                  <ns:dateNaissance>%s</ns:dateNaissance>
                </ns:VerifierPermis>
                """.formatted(namespace, escape(numero), dateNaissance);

        WebServiceMessageExtractor<PermisResult> extractor = message ->
                readResult(message, namespace);

        try {
            PermisResult result = webServiceTemplate.sendAndReceive(
                    properties.url(),
                    message -> {
                        if (message instanceof SoapMessage soapMessage) {
                            soapMessage.setSoapAction(soapAction);
                        }
                        TransformerFactory.newInstance().newTransformer().transform(
                                new StreamSource(new StringReader(payload)), message.getPayloadResult());
                    },
                    extractor);
            if (result == null) {
                throw new PermisUnavailableException("empty SOAP response from permis-service");
            }
            return result;
        } catch (SoapFaultClientException ex) {
            throw mapFault(ex);
        } catch (PermisFaultException ex) {
            throw ex;
        } catch (Exception ex) {
            log.debug("SOAP permit check failed: {}", ex.toString());
            throw new PermisUnavailableException("permis-service SOAP call failed: " + ex.getMessage(), ex);
        }
    }

    private PermisResult readResult(WebServiceMessage message, String namespace) throws TransformerException {
        DOMResult domResult = new DOMResult();
        TransformerFactory.newInstance().newTransformer().transform(message.getPayloadSource(), domResult);

        org.w3c.dom.Node root = domResult.getNode() == null ? null : domResult.getNode().getFirstChild();
        Boolean valide = findBoolean(root, "valide", namespace);
        if (valide == null) {
            valide = findBoolean(root, "valide", null);
        }
        if (valide == null) {
            valide = findBoolean(root, "valid", null);
        }
        if (valide == null) {
            throw new PermisUnavailableException("SOAP response did not contain a validity flag");
        }
        return valide ? PermisResult.accepted() : PermisResult.rejected();
    }

    private Boolean findBoolean(org.w3c.dom.Node node, String localName, String namespace) {
        while (node != null) {
            if (node.getNodeType() == org.w3c.dom.Node.ELEMENT_NODE
                    && localName.equals(node.getLocalName())
                    && (namespace == null || namespace.equals(node.getNamespaceURI()))) {
                String value = node.getTextContent().trim();
                if ("true".equalsIgnoreCase(value) || "1".equals(value)) {
                    return true;
                }
                if ("false".equalsIgnoreCase(value) || "0".equals(value)) {
                    return false;
                }
            }
            Boolean nested = findBoolean(node.getFirstChild(), localName, namespace);
            if (nested != null) {
                return nested;
            }
            node = node.getNextSibling();
        }
        return null;
    }

    private RuntimeException mapFault(SoapFaultClientException ex) {
        SoapFaultDetail detail = ex.getSoapFault().getFaultDetail();
        if (detail != null) {
            Iterator<SoapFaultDetailElement> entries = detail.getDetailEntries();
            while (entries.hasNext()) {
                String name = entries.next().getName().getLocalPart();
                if (name.contains("PermisExpire")) {
                    return new PermisExpireFaultException("Permis expired: " + ex.getMessage());
                }
                if (name.contains("PermisInconnu")) {
                    return new PermisInconnuFaultException("Unknown permit: " + ex.getMessage());
                }
            }
        }
        return new PermisFaultException("permis-service fault: " + ex.getMessage());
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
