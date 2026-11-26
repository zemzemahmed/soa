package com.localdrive.reservation.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI reservationApi() {
        return new OpenAPI().info(new Info()
                .title("LocaDrive reservation-service API")
                .version("v1")
                .description("Manages clients and reservations; orchestrates permis-service (SOAP) " +
                        "and flotte-service (gRPC)."));
    }
}
