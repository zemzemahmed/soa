package com.localdrive.reservation.controller;

import com.localdrive.reservation.client.FlotteTimeoutException;
import com.localdrive.reservation.dto.ReservationCreation;
import com.localdrive.reservation.dto.ReservationResponse;
import com.localdrive.reservation.entity.StatutReservation;
import com.localdrive.reservation.exception.ClientNotFoundException;
import com.localdrive.reservation.exception.PermisInvalidException;
import com.localdrive.reservation.exception.ReservationConflictException;
import com.localdrive.reservation.exception.ReservationNotFoundException;
import com.localdrive.reservation.exception.GlobalExceptionHandler;
import com.localdrive.reservation.service.ReservationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ReservationController.class)
@Import(GlobalExceptionHandler.class)
class ReservationControllerTest {

    private static final String URL = "/api/v1/reservations";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReservationService reservationService;

    @Test
    void createConfirmedReturns201WithLocation() throws Exception {
        when(reservationService.create(any())).thenReturn(new ReservationCreation(response(1L, StatutReservation.CONFIRMEE), false));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", URL + "/1"))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.statut").value("CONFIRMEE"));
    }

    @Test
    void createFallbackReturns202() throws Exception {
        when(reservationService.create(any())).thenReturn(
                new ReservationCreation(response(2L, StatutReservation.EN_ATTENTE_VERIFICATION), true));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.statut").value("EN_ATTENTE_VERIFICATION"));
    }

    @Test
    void unknownClientReturns404WithErrorBody() throws Exception {
        when(reservationService.create(any())).thenThrow(new ClientNotFoundException(99L));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Client not found: 99"))
                .andExpect(jsonPath("$.path").value(URL));
    }

    @Test
    void conflictReturns409() throws Exception {
        when(reservationService.create(any())).thenThrow(new ReservationConflictException("already booked"));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("already booked"));
    }

    @Test
    void invalidPermitReturns422() throws Exception {
        when(reservationService.create(any())).thenThrow(new PermisInvalidException("Invalid driving permit"));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422));
    }

    @Test
    void flotteTimeoutReturns504() throws Exception {
        when(reservationService.create(any())).thenThrow(new FlotteTimeoutException("deadline exceeded"));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.status").value(504));
    }

    @Test
    void invalidDateRangeReturns400() throws Exception {
        String body = """
                {"clientId":1,"vehiculeId":"V-1","dateDebut":"2026-12-05","dateFin":"2026-12-01"}
                """;

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("dateFin")));
    }

    @Test
    void getUnknownReservationReturns404() throws Exception {
        when(reservationService.get(42L)).thenThrow(new ReservationNotFoundException(42L));

        mockMvc.perform(get(URL + "/42"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.path").value(URL + "/42"));
    }

    @Test
    void cancelReturns200() throws Exception {
        when(reservationService.cancel(eq(1L), any())).thenReturn(response(1L, StatutReservation.ANNULEE));

        mockMvc.perform(patch(URL + "/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statut\":\"ANNULEE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("ANNULEE"));
    }

    @Test
    void cancelWithWrongStatusReturns400() throws Exception {
        when(reservationService.cancel(eq(1L), any()))
                .thenThrow(new IllegalArgumentException("Only ANNULEE is accepted when cancelling a reservation"));

        mockMvc.perform(patch(URL + "/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statut\":\"CONFIRMEE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    private String validBody() {
        return """
                {"clientId":1,"vehiculeId":"V-1","dateDebut":"2026-12-01","dateFin":"2026-12-05"}
                """;
    }

    private ReservationResponse response(Long id, StatutReservation statut) {
        return new ReservationResponse(id, 1L, "V-1", LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 5), statut, Instant.now());
    }
}
