package com.localdrive.reservation.service;

import com.localdrive.reservation.client.FlotteClient;
import com.localdrive.reservation.client.PermisResult;
import com.localdrive.reservation.client.VehiculeIndisponibleException;
import com.localdrive.reservation.dto.CancelRequest;
import com.localdrive.reservation.dto.ReservationCreateRequest;
import com.localdrive.reservation.dto.ReservationCreation;
import com.localdrive.reservation.entity.Client;
import com.localdrive.reservation.entity.Reservation;
import com.localdrive.reservation.entity.StatutReservation;
import com.localdrive.reservation.exception.ClientNotFoundException;
import com.localdrive.reservation.exception.InvalidReservationDatesException;
import com.localdrive.reservation.exception.PermisInvalidException;
import com.localdrive.reservation.exception.ReservationConflictException;
import com.localdrive.reservation.repository.ClientRepository;
import com.localdrive.reservation.repository.ReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReservationServiceTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 1);
    private static final LocalDate END = LocalDate.of(2026, 12, 5);

    @Mock
    private ReservationRepository reservationRepository;
    @Mock
    private ClientRepository clientRepository;
    @Mock
    private PermisCheckService permisCheckService;
    @Mock
    private FlotteClient flotteClient;

    @InjectMocks
    private ReservationService service;

    private ReservationCreateRequest request;

    @BeforeEach
    void setUp() {
        request = new ReservationCreateRequest(1L, "V-1", START, END);
    }

    @Test
    void overlapReturnsConflictAndSkipsDownstreamCalls() {
        when(clientRepository.findById(1L)).thenReturn(Optional.of(client("PERMIS-OK")));
        when(reservationRepository.existsOverlap(
                eq("V-1"), eq(StatutReservation.ANNULEE), eq(START), eq(END))).thenReturn(true);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(ReservationConflictException.class)
                .hasMessageContaining("already reserved");

        verifyNoInteractions(permisCheckService, flotteClient);
    }

    @Test
    void invalidPermitReturnsUnprocessable() {
        stubNoOverlap();
        when(permisCheckService.verifier(any(), any())).thenReturn(PermisResult.rejected());

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(PermisInvalidException.class);

        verifyNoInteractions(flotteClient);
    }

    @Test
    void unavailableVehicleReturnsConflict() {
        stubNoOverlap();
        when(permisCheckService.verifier(any(), any())).thenReturn(PermisResult.accepted());
        when(flotteClient.verifierDisponibilite("V-1", START, END)).thenReturn(false);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(VehiculeIndisponibleException.class);

        verify(flotteClient, never()).bloquerVehicule(any(), any(), any());
    }

    @Test
    void successSavesConfirmedReservation() {
        stubNoOverlap();
        when(permisCheckService.verifier(any(), any())).thenReturn(PermisResult.accepted());
        when(flotteClient.verifierDisponibilite("V-1", START, END)).thenReturn(true);
        when(reservationRepository.saveAndFlush(any(Reservation.class))).thenAnswer(invocation -> {
            Reservation saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 10L);
            return saved;
        });

        ReservationCreation result = service.create(request);

        assertThat(result.pendingVerification()).isFalse();
        assertThat(result.reservation().id()).isEqualTo(10L);
        assertThat(result.reservation().statut()).isEqualTo(StatutReservation.CONFIRMEE);
        assertThat(result.reservation().createdAt()).isNotNull();
        verify(flotteClient).bloquerVehicule("V-1", START, END);
    }

    @Test
    void soapDownSavesPendingVerificationWithoutCallingFlotte() {
        stubNoOverlap();
        when(permisCheckService.verifier(any(), any())).thenReturn(PermisResult.unavailable());
        when(reservationRepository.saveAndFlush(any(Reservation.class))).thenAnswer(invocation -> {
            Reservation saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 11L);
            return saved;
        });

        ReservationCreation result = service.create(request);

        assertThat(result.pendingVerification()).isTrue();
        assertThat(result.reservation().statut()).isEqualTo(StatutReservation.EN_ATTENTE_VERIFICATION);
        verifyNoInteractions(flotteClient);
    }

    @Test
    void unknownClientReturnsNotFound() {
        when(clientRepository.findById(99L)).thenReturn(Optional.empty());
        ReservationCreateRequest unknown = new ReservationCreateRequest(99L, "V-1", START, END);

        assertThatThrownBy(() -> service.create(unknown)).isInstanceOf(ClientNotFoundException.class);
        verifyNoInteractions(permisCheckService, flotteClient);
    }

    @Test
    void invalidDateRangeIsRejected() {
        ReservationCreateRequest invalid = new ReservationCreateRequest(1L, "V-1", END, START);

        assertThatThrownBy(() -> service.create(invalid)).isInstanceOf(InvalidReservationDatesException.class);
        verifyNoInteractions(clientRepository, permisCheckService, flotteClient);
    }

    @Test
    void cancelSetsStatusToCancelled() {
        Reservation reservation = new Reservation(1L, "V-1", START, END, StatutReservation.CONFIRMEE, null);
        ReflectionTestUtils.setField(reservation, "id", 5L);
        when(reservationRepository.findById(5L)).thenReturn(Optional.of(reservation));
        when(reservationRepository.saveAndFlush(reservation)).thenReturn(reservation);

        var response = service.cancel(5L, new CancelRequest(StatutReservation.ANNULEE));

        assertThat(response.statut()).isEqualTo(StatutReservation.ANNULEE);
    }

    private void stubNoOverlap() {
        when(clientRepository.findById(1L)).thenReturn(Optional.of(client("PERMIS-OK")));
        when(reservationRepository.existsOverlap(
                any(), any(), any(), any())).thenReturn(false);
    }

    private Client client(String permitNumber) {
        return new Client("Doe", "Jane", "jane@example.com", permitNumber, LocalDate.of(1990, 1, 1));
    }
}
