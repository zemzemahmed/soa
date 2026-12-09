package com.localdrive.permis.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class NoDoctypeSoapFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path == null || !path.startsWith("/ws");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        CachedBodyHttpServletRequest wrapped = new CachedBodyHttpServletRequest(request);
        String body = new String(wrapped.getCachedBody(), StandardCharsets.UTF_8);
        String upper = body.toUpperCase();
        if (upper.contains("<!DOCTYPE") || upper.contains("<!ENTITY")) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            response.setContentType("text/xml;charset=UTF-8");
            String fault = "<SOAP-ENV:Envelope xmlns:SOAP-ENV=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                    + "<SOAP-ENV:Body><SOAP-ENV:Fault>"
                    + "<faultcode>SOAP-ENV:Client</faultcode>"
                    + "<faultstring xml:lang=\"en\">DOCTYPE is not allowed</faultstring>"
                    + "</SOAP-ENV:Fault></SOAP-ENV:Body></SOAP-ENV:Envelope>";
            response.getOutputStream().write(fault.getBytes(StandardCharsets.UTF_8));
            return;
        }
        filterChain.doFilter(wrapped, response);
    }
}