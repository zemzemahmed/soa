package com.locadrive.flotte.service;

import com.locadrive.flotte.exception.InvalidFlotteRequestException;
import com.locadrive.flotte.exception.VehicleNotFoundException;
import com.locadrive.flotte.exception.VehicleUnavailableException;
import com.locadrive.flotte.model.Vehicle;
import com.locadrive.flotte.model.VehicleStatus;
import com.locadrive.flotte.repository.InMemoryReservationBlockRepository;
import com.locadrive.flotte.repository.InMemoryVehicleRepository;
import com.locadrive.flotte.repository.ReservationBlockRepository.BlockAttemptResult;
import com.locadrive.flotte.repository.ReservationBlockRepository.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VehicleReservationServiceTest {

    private InMemoryVehicleRepository vehicleRepository;
    private InMemoryReservationBlockRepository blockRepository;
    private VehicleReservationService service;

    @BeforeEach
    void setUp() {
        vehicleRepository = InMemoryVehicleRepository.withDefaultVehicles();
        vehicleRepository.save(new Vehicle(
                "VH-MAINT", "999-TUN-0001", "Fiat", "Tipo", VehicleStatus.MAINTENANCE));
        blockRepository = new InMemoryReservationBlockRepository();
        service = new VehicleReservationService(vehicleRepository, blockRepository);
    }

    @Test
    void shouldAllowAdjacentNonOverlappingReservations() {
        BlockAttemptResult first = service.bloquerVehicule("VH-101", "2026-12-10", "2026-12-12", "RES-1");
        assertEquals(Outcome.CREATED, first.outcome());

        AvailabilityDecision adjacentAfter = service.verifierDisponibilite("VH-101", "2026-12-12", "2026-12-15");
        assertTrue(adjacentAfter.disponible());

        BlockAttemptResult second = service.bloquerVehicule("VH-101", "2026-12-12", "2026-12-15", "RES-2");
        assertEquals(Outcome.CREATED, second.outcome());
        assertEquals(2, blockRepository.findByVehiculeId("VH-101").size());
    }

    @Test
    void shouldReturnUnavailableForMaintenanceVehicleDuringCheckAndRejectBlock() {
        AvailabilityDecision decision = service.verifierDisponibilite("VH-MAINT", "2026-12-10", "2026-12-12");
        assertFalse(decision.disponible());

        assertThrows(VehicleUnavailableException.class,
                () -> service.bloquerVehicule("VH-MAINT", "2026-12-10", "2026-12-12", "RES-MAINT"));
    }

    @Test
    void shouldRejectConflictingReservationIdReuse() {
        service.bloquerVehicule("VH-101", "2026-12-10", "2026-12-12", "RES-SHARED");

        // Same reservation ID on different dates -> conflict
        assertThrows(VehicleUnavailableException.class,
                () -> service.bloquerVehicule("VH-101", "2026-12-14", "2026-12-16", "RES-SHARED"));

        // Same reservation ID on a different vehicle -> conflict
        assertThrows(VehicleUnavailableException.class,
                () -> service.bloquerVehicule("VH-102", "2026-12-10", "2026-12-12", "RES-SHARED"));
    }

    @Test
    void shouldThrowNotFoundForUnknownVehicle() {
        assertThrows(VehicleNotFoundException.class,
                () -> service.verifierDisponibilite("VH-UNKNOWN", "2026-12-10", "2026-12-12"));
        assertThrows(VehicleNotFoundException.class,
                () -> service.bloquerVehicule("VH-UNKNOWN", "2026-12-10", "2026-12-12", "RES-1"));
    }

    @Test
    void shouldRejectBlankReservationId() {
        assertThrows(InvalidFlotteRequestException.class,
                () -> service.bloquerVehicule("VH-101", "2026-12-10", "2026-12-12", " "));
    }

    @Test
    void shouldRejectFullyEnclosingAndEnclosedOverlaps() {
        service.bloquerVehicule("VH-103", "2026-12-10", "2026-12-15", "RES-BASE");

        // Enclosed
        assertThrows(VehicleUnavailableException.class,
                () -> service.bloquerVehicule("VH-103", "2026-12-11", "2026-12-14", "RES-ENC"));
        // Enclosing
        assertThrows(VehicleUnavailableException.class,
                () -> service.bloquerVehicule("VH-103", "2026-12-08", "2026-12-18", "RES-OUT"));
        // Partial start overlap
        assertThrows(VehicleUnavailableException.class,
                () -> service.bloquerVehicule("VH-103", "2026-12-09", "2026-12-11", "RES-PART1"));
        // Partial end overlap
        assertThrows(VehicleUnavailableException.class,
                () -> service.bloquerVehicule("VH-103", "2026-12-14", "2026-12-17", "RES-PART2"));

        assertEquals(List.of("RES-BASE"),
                blockRepository.findByVehiculeId("VH-103").stream().map(b -> b.reservationId()).toList());
    }

    @Test
    void shouldReleaseBlockIdempotentlyAndFilterByReservationIdWhenProvided() {
        service.bloquerVehicule("VH-101", "2026-12-10", "2026-12-12", "RES-REL-1");

        // Mismatched reservationId does not release
        VehicleReservationService.ReleaseDecision mismatch = service.libererVehicule(
                "VH-101", "2026-12-10", "2026-12-12", "RES-OTHER");
        assertTrue(mismatch.success());
        assertEquals(0, mismatch.blocsLiberes());
        assertFalse(service.verifierDisponibilite("VH-101", "2026-12-10", "2026-12-12").disponible());

        // Matching reservationId (or empty reservationId) releases cleanly
        VehicleReservationService.ReleaseDecision released = service.libererVehicule(
                "VH-101", "2026-12-10", "2026-12-12", "RES-REL-1");
        assertTrue(released.success());
        assertEquals(1, released.blocsLiberes());
        assertTrue(service.verifierDisponibilite("VH-101", "2026-12-10", "2026-12-12").disponible());

        // Releasing again is idempotent
        VehicleReservationService.ReleaseDecision second = service.libererVehicule(
                "VH-101", "2026-12-10", "2026-12-12", "RES-REL-1");
        assertTrue(second.success());
        assertEquals(0, second.blocsLiberes());
    }

    @Test
    void libererVehiculeShouldValidateInputsAndUnknownVehicle() {
        assertThrows(VehicleNotFoundException.class,
                () -> service.libererVehicule("VH-UNKNOWN", "2026-12-10", "2026-12-12", ""));
        assertThrows(InvalidFlotteRequestException.class,
                () -> service.libererVehicule("VH-101", "2026-12-12", "2026-12-10", ""));
    }
}
