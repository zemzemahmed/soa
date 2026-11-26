package com.localdrive.reservation.controller;

import com.localdrive.reservation.dto.CancelRequest;
import com.localdrive.reservation.dto.ReservationCreation;
import com.localdrive.reservation.dto.ReservationCreateRequest;
import com.localdrive.reservation.dto.ReservationResponse;
import com.localdrive.reservation.service.ReservationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/reservations")
@Tag(name = "Reservations", description = "Reservation creation, lookup and cancellation")
public class ReservationController {

    private final ReservationService reservationService;

    public ReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @PostMapping
    @Operation(summary = "Create a reservation",
            description = "Checks local overlaps, then permis-service (SOAP), then flotte-service (gRPC). " +
                    "Returns 202 when the permit check falls back to EN_ATTENTE_VERIFICATION.")
    @ApiResponse(responseCode = "201", description = "Reservation confirmed")
    @ApiResponse(responseCode = "202", description = "Reservation pending permit verification")
    @ApiResponse(responseCode = "400", description = "Validation error")
    @ApiResponse(responseCode = "404", description = "Client or vehicle not found")
    @ApiResponse(responseCode = "409", description = "Date conflict or vehicle unavailable")
    @ApiResponse(responseCode = "422", description = "Invalid or expired permit")
    @ApiResponse(responseCode = "503", description = "Flotte-service unavailable")
    @ApiResponse(responseCode = "504", description = "Flotte-service deadline exceeded")
    public ResponseEntity<ReservationResponse> create(@Valid @RequestBody ReservationCreateRequest request) {
        ReservationCreation result = reservationService.create(request);
        HttpStatus status = result.pendingVerification() ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header(HttpHeaders.LOCATION, "/api/v1/reservations/" + result.reservation().id())
                .body(result.reservation());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a reservation by id")
    @ApiResponse(responseCode = "200", description = "Reservation found")
    @ApiResponse(responseCode = "404", description = "Reservation not found")
    public ReservationResponse get(@PathVariable Long id) {
        return reservationService.get(id);
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Cancel a reservation", description = "Body must be {\"statut\":\"ANNULEE\"}.")
    @ApiResponse(responseCode = "200", description = "Reservation cancelled (idempotent)")
    @ApiResponse(responseCode = "400", description = "Invalid status")
    @ApiResponse(responseCode = "404", description = "Reservation not found")
    public ReservationResponse cancel(@PathVariable Long id, @Valid @RequestBody CancelRequest request) {
        return reservationService.cancel(id, request);
    }
}
