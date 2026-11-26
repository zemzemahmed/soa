package com.localdrive.reservation.controller;

import com.localdrive.reservation.dto.ClientResponse;
import com.localdrive.reservation.dto.ReservationResponse;
import com.localdrive.reservation.entity.StatutReservation;
import com.localdrive.reservation.exception.ClientNotFoundException;
import com.localdrive.reservation.exception.EmailAlreadyExistsException;
import com.localdrive.reservation.exception.GlobalExceptionHandler;
import com.localdrive.reservation.service.ClientService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ClientController.class)
@Import(GlobalExceptionHandler.class)
class ClientControllerTest {

    private static final String URL = "/api/v1/clients";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ClientService clientService;

    @Test
    void createReturns201WithLocation() throws Exception {
        when(clientService.create(any())).thenReturn(clientResponse(1L));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", URL + "/1"))
                .andExpect(jsonPath("$.email").value("jane@example.com"));
    }

    @Test
    void createWithInvalidEmailReturns400() throws Exception {
        String body = """
                {"nom":"Doe","prenom":"Jane","email":"not-an-email",
                 "numeroPermis":"P-1","dateNaissance":"1990-01-01"}
                """;

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.path").value(URL));
    }

    @Test
    void duplicateEmailReturns409() throws Exception {
        when(clientService.create(any())).thenThrow(new EmailAlreadyExistsException("jane@example.com"));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void getReturns200() throws Exception {
        when(clientService.get(1L)).thenReturn(clientResponse(1L));

        mockMvc.perform(get(URL + "/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    void getUnknownClientReturns404() throws Exception {
        when(clientService.get(99L)).thenThrow(new ClientNotFoundException(99L));

        mockMvc.perform(get(URL + "/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.message").value("Client not found: 99"));
    }

    @Test
    void historyReturns200() throws Exception {
        when(clientService.history(1L)).thenReturn(List.of(new ReservationResponse(
                3L, 1L, "V-1", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5),
                StatutReservation.CONFIRMEE, Instant.now())));

        mockMvc.perform(get(URL + "/1/reservations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].vehiculeId").value("V-1"))
                .andExpect(jsonPath("$[0].statut").value("CONFIRMEE"));
    }

    private String validBody() {
        return """
                {"nom":"Doe","prenom":"Jane","email":"jane@example.com",
                 "numeroPermis":"P-1","dateNaissance":"1990-01-01"}
                """;
    }

    private ClientResponse clientResponse(Long id) {
        return new ClientResponse(id, "Doe", "Jane", "jane@example.com", "P-1", LocalDate.of(1990, 1, 1));
    }
}
