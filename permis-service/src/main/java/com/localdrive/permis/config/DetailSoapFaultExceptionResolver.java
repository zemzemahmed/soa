package com.localdrive.permis.config;

import com.localdrive.permis.exception.InvalidPermisRequestException;
import com.localdrive.permis.exception.PermisExpireException;
import com.localdrive.permis.exception.PermisInconnuException;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Marshaller;
import org.springframework.ws.soap.SoapFault;
import org.springframework.ws.soap.SoapFaultDetail;
import org.springframework.ws.soap.server.endpoint.AbstractSoapFaultDefinitionExceptionResolver;
import org.springframework.ws.soap.server.endpoint.SoapFaultDefinition;

/**
 * Custom SOAP Fault resolver that adds structured detail elements
 * (PermisInconnuFault / PermisExpireFault) inside the SOAP Fault detail,
 * using the JAXB-generated classes from permis.xsd.
 *
 * A simple @SoapFault annotation does not fill the detail element;
 * this resolver overrides customizeFault to marshal the JAXB fault
 * object directly into the detail.
 */
public class DetailSoapFaultExceptionResolver extends AbstractSoapFaultDefinitionExceptionResolver {

    private static final SoapFaultDefinition CLIENT_FAULT;

    static {
        CLIENT_FAULT = new SoapFaultDefinition();
        CLIENT_FAULT.setFaultCode(SoapFaultDefinition.CLIENT);
    }

    private final JAXBContext jaxbContext;

    public DetailSoapFaultExceptionResolver() throws JAXBException {
        this.jaxbContext = JAXBContext.newInstance(
                com.localdrive.permis.ws.PermisInconnuFault.class,
                com.localdrive.permis.ws.PermisExpireFault.class);
        setOrder(1);
    }

    @Override
    protected SoapFaultDefinition getFaultDefinition(Object endpoint, Exception ex) {
        if (ex instanceof PermisInconnuException || ex instanceof PermisExpireException
                || ex instanceof InvalidPermisRequestException) {
            return CLIENT_FAULT;
        }
        return null;
    }

    @Override
    protected void customizeFault(Object endpoint, Exception ex, SoapFault fault) {
        if (ex instanceof PermisInconnuException e) {
            var detail = new com.localdrive.permis.ws.PermisInconnuFault();
            detail.setNumeroPermis(e.getNumeroPermis());
            detail.setMessage(e.getMessage());
            marshalDetail(fault, detail);
        } else if (ex instanceof PermisExpireException e) {
            var detail = new com.localdrive.permis.ws.PermisExpireFault();
            detail.setNumeroPermis(e.getNumeroPermis());
            detail.setMessage(e.getMessage());
            marshalDetail(fault, detail);
        }
    }

    private void marshalDetail(SoapFault fault, Object detailObject) {
        try {
            SoapFaultDetail faultDetail = fault.addFaultDetail();
            Marshaller marshaller = jaxbContext.createMarshaller();
            marshaller.setProperty(Marshaller.JAXB_FRAGMENT, true);
            marshaller.marshal(detailObject, faultDetail.getResult());
        } catch (JAXBException e) {
            logger.warn("Failed to marshal SOAP fault detail", e);
        }
    }
}
