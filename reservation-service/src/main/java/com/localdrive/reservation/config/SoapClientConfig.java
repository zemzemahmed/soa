package com.localdrive.reservation.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.transport.http.HttpUrlConnectionMessageSender;

import java.time.Duration;

/**
 * SOAP transport for permis-service, active for every profile except "stub".
 * Explicit connect/read timeouts are applied here; retry and circuit breaking are
 * handled by {@code PermisCheckService}.
 */
@Configuration
@Profile("!stub")
public class SoapClientConfig {

    @Bean
    public WebServiceTemplate permisWebServiceTemplate(PermisProperties properties) {
        HttpUrlConnectionMessageSender sender = new HttpUrlConnectionMessageSender();
        Duration timeout = Duration.ofMillis(properties.timeoutMs());
        sender.setConnectionTimeout(timeout);
        sender.setReadTimeout(timeout);
        WebServiceTemplate template = new WebServiceTemplate();
        template.setMessageSender(sender);
        return template;
    }
}
