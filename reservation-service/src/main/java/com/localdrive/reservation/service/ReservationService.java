package com.localdrive.reservation.service;

import com.localdrive.reservation.client.FlotteClient;
import com.localdrive.reservation.client.PermisResult;
import com.localdrive.reservation.client.VehiculeIndisponibleException;
import com.localdrive.reservation.dto.CancelRequest;
import com.localdrive.reservation.dto.ReservationCreation;
import com.localdrive.reservation.dto.ReservationCreateRequest;
import com.localdrive.reservation.dto.ReservationResponse;
import com.localdrive.reservation.entity.Client;
import com.localdrive.reservation.entity.Reservation;
import com.localdrive.reservation.entity.StatutReservation;
import com.localdrive.reservation.exception.ClientNotFoundException;
import com.localdrive.reservation.exception.InvalidReservationDatesException;
import com.localdrive.reservation.exception.PermisInvalidException;
import com.localdrive.reservation.exception.ReservationConflictException;
import com.localdrive.reservation.exception.ReservationNotFoundException;
import com.localdrive.reservation.repository.ClientRepository;
import com.localdrive.reservation.repository.ReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@Transactional(readOnly = true)
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);

    private final ReservationRepository reservationRepository;
    private final ClientRepository clientRepository;
    private final PermisCheckService permisCheckService;
    private final FlotteClient flotteClient;

    public ReservationService(ReservationRepository reservationRepository,
                              ClientRepository clientRepository,
                              PermisCheckService permisCheckService,
                              FlotteClient flotteClient) {
        this.reservationRepository = reservationRepository;
        this.clientRepository = clientRepository;
        this.permisCheckService = permisCheckService;
        this.flotteClient = flotteClient;
    }

    @Transactional
    public ReservationCreation create(ReservationCreateRequest request) {
        if (!request.isDateFinValide()) {
            throw new InvalidReservationDatesException();
        }

        Client client = clientRepository.findById(request.clientId())
                .orElseThrow(() -> new ClientNotFoundException(request.clientId()));

        ensureNoLocalOverlap(request);

        PermisResult permis = permisCheckService.verifier(client.getNumeroPermis(), client.getDateNaissance());
        if (!permis.verifie()) {
            // Fallback: no flotte-service call, reservation stays pending verification.
            return new ReservationCreation(save(request, StatutReservation.EN_ATTENTE_VERIFICATION), true);
        }
        if (!permis.valide()) {
            throw new PermisInvalidException("Invalid driving permit for client " + client.getId());
        }

        if (!flotteClient.verifierDisponibilite(request.vehiculeId(), request.dateDebut(), request.dateFin())) {
            throw new VehiculeIndisponibleException("Vehicle not available: " + request.vehiculeId());
        }
        flotteClient.bloquerVehicule(request.vehiculeId(), request.dateDebut(), request.dateFin());

        try {
            return new ReservationCreation(save(request, StatutReservation.CONFIRMEE), false);
        } catch (RuntimeException ex) {
            try {
                flotteClient.libererVehicule(request.vehiculeId(), request.dateDebut(), request.dateFin());
            } catch (RuntimeException releaseEx) {
                log.warn("Best-effort flotte release failed after DB save failure for vehicle {}: {}",
                        request.vehiculeId(), releaseEx.getMessage(), releaseEx);
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public ReservationResponse get(Long id) {
        return ReservationResponse.from(findReservation(id));
    }

    @Transactional
    public ReservationResponse cancel(Long id, CancelRequest request) {
        if (request.statut() != StatutReservation.ANNULEE) {
            throw new IllegalArgumentException("Only ANNULEE is accepted when cancelling a reservation");
        }
        Reservation reservation = findReservation(id);
        if (reservation.getStatut() == StatutReservation.ANNULEE) {
            return ReservationResponse.from(reservation);
        }
        if (reservation.getStatut() == StatutReservation.CONFIRMEE) {
            flotteClient.libererVehicule(
                    reservation.getVehiculeId(),
                    reservation.getDateDebut(),
                    reservation.getDateFin());
        }
        reservation.setStatut(StatutReservation.ANNULEE);
        return ReservationResponse.from(reservationRepository.saveAndFlush(reservation));
    }

    private void ensureNoLocalOverlap(ReservationCreateRequest request) {
        boolean overlap = reservationRepository.existsOverlap(
                request.vehiculeId(), StatutReservation.ANNULEE,
                request.dateDebut(), request.dateFin());
        if (overlap) {
            throw new ReservationConflictException(
                    "Vehicle " + request.vehiculeId() + " is already reserved for these dates");
        }
    }

    private ReservationResponse save(ReservationCreateRequest request, StatutReservation statut) {
        Reservation reservation = new Reservation(
                request.clientId(), request.vehiculeId(), request.dateDebut(), request.dateFin(),
                statut, Instant.now());
        try {
            return ReservationResponse.from(reservationRepository.saveAndFlush(reservation));
        } catch (DataIntegrityViolationException ex) {
            // The PostgreSQL exclusion constraint is the last line of defence under concurrency.
            throw new ReservationConflictException(
                    "Vehicle " + request.vehiculeId() + " is already reserved for these dates");
        }
    }

    private Reservation findReservation(Long id) {
        return reservationRepository.findById(id).orElseThrow(() -> new ReservationNotFoundException(id));
    }
}
