package com.localdrive.permis.config;

import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.config.annotation.EnableWs;
import org.springframework.ws.transport.http.MessageDispatcherServlet;
import org.springframework.ws.wsdl.wsdl11.SimpleWsdl11Definition;
import org.springframework.ws.wsdl.WsdlDefinition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;
import jakarta.xml.bind.JAXBException;

@EnableWs
@Configuration
public class WebServiceConfig {

    /**
     * Maps the MessageDispatcherServlet to /ws/*.
     */
    @Bean
    public ServletRegistrationBean<MessageDispatcherServlet> messageDispatcherServlet(
            ApplicationContext applicationContext) {
        MessageDispatcherServlet servlet = new MessageDispatcherServlet();
        servlet.setApplicationContext(applicationContext);
        // Do NOT set transformWsdlLocations — we serve the hand-written WSDL as-is
        servlet.setTransformWsdlLocations(false);
        return new ServletRegistrationBean<>(servlet, "/ws/*");
    }

    /**
     * Exposes the hand-written WSDL at /ws/permis.wsdl.
     * The bean name "permis" maps to the URL path segment.
     */
    @Bean(name = "permis")
    public WsdlDefinition permisWsdlDefinition() {
        SimpleWsdl11Definition wsdlDefinition = new SimpleWsdl11Definition();
        wsdlDefinition.setWsdl(new ClassPathResource("permis.wsdl"));
        return wsdlDefinition;
    }

    /**
     * Exposes the XSD at /ws/permis-schema.xsd.
     * The bean name "permis-schema" determines the URL path segment.
     */
    @Bean(name = "permis-schema")
    public XsdSchema permisSchema() {
        return new SimpleXsdSchema(new ClassPathResource("permis.xsd"));
    }

    /**
     * Registers the custom SOAP fault resolver that marshals
     * PermisInconnuFault / PermisExpireFault into the fault detail element.
     */
    @Bean
    public DetailSoapFaultExceptionResolver detailSoapFaultExceptionResolver() throws JAXBException {
        return new DetailSoapFaultExceptionResolver();
    }
}
