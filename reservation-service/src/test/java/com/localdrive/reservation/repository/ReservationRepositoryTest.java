package com.localdrive.reservation.repository;

import com.localdrive.reservation.entity.Client;
import com.localdrive.reservation.entity.Reservation;
import com.localdrive.reservation.entity.StatutReservation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@ActiveProfiles("stub")
class ReservationRepositoryTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("reservations")
            .withUsername("reservations")
            .withPassword("reservations");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private ClientRepository clientRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Test
    void persistsAndFindsReservationsByClient() {
        Client client = saveClient("repo-a@example.com");
        Reservation saved = reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "REPO-A", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5),
                StatutReservation.CONFIRMEE, Instant.now()));

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(reservationRepository.findById(saved.getId())).isPresent();
        assertThat(reservationRepository.findByClientIdOrderByCreatedAtDescIdDesc(client.getId()))
                .extracting(Reservation::getVehiculeId).containsExactly("REPO-A");
    }

    @Test
    void historyIsOrderedByCreationTimeNotRentalStartDate() {
        Client client = saveClient("repo-order@example.com");
        Instant first = Instant.parse("2026-11-30T10:00:00Z");
        Instant second = first.plusSeconds(60);
        Instant third = second.plusSeconds(60);

        reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "ORDER-LATEST-DATE", LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12),
                StatutReservation.CONFIRMEE, first));
        reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "ORDER-EARLIEST-DATE", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3),
                StatutReservation.CONFIRMEE, second));
        reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "ORDER-MIDDLE-DATE", LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 7),
                StatutReservation.CONFIRMEE, third));

        assertThat(reservationRepository.findByClientIdOrderByCreatedAtDescIdDesc(client.getId()))
                .extracting(Reservation::getVehiculeId)
                .containsExactly("ORDER-MIDDLE-DATE", "ORDER-EARLIEST-DATE", "ORDER-LATEST-DATE");
    }

    @Test
    void historyBreaksCreatedAtTiesByIdDescending() {
        Client client = saveClient("repo-tie@example.com");
        Instant same = Instant.parse("2026-11-30T12:00:00Z");

        Reservation first = reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "TIE-1", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3),
                StatutReservation.CONFIRMEE, same));
        Reservation second = reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "TIE-2", LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 7),
                StatutReservation.CONFIRMEE, same));
        Reservation third = reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "TIE-3", LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12),
                StatutReservation.CONFIRMEE, same));

        assertThat(reservationRepository.findByClientIdOrderByCreatedAtDescIdDesc(client.getId()))
                .extracting(Reservation::getId)
                .containsExactly(third.getId(), second.getId(), first.getId());
    }

    @Test
    void overlapQueryDetectsOnlyActiveReservations() {
        Client client = saveClient("repo-b@example.com");
        reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "REPO-B", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5),
                StatutReservation.CONFIRMEE, Instant.now()));

        assertThat(reservationRepository.existsOverlap(
                "REPO-B", StatutReservation.ANNULEE,
                LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 8))).isTrue();

        assertThat(reservationRepository.existsOverlap(
                "REPO-B", StatutReservation.ANNULEE,
                LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 8))).isFalse();
    }

    @Test
    void databaseRejectsOverlappingActiveReservations() {
        Client client = saveClient("repo-c@example.com");
        reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "REPO-C", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5),
                StatutReservation.CONFIRMEE, Instant.now()));

        assertThatThrownBy(() -> reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "REPO-C", LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 8),
                StatutReservation.CONFIRMEE, Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void cancelledReservationDoesNotBlockANewOne() {
        Client client = saveClient("repo-d@example.com");
        reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "REPO-D", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5),
                StatutReservation.ANNULEE, Instant.now()));

        Reservation next = reservationRepository.saveAndFlush(new Reservation(
                client.getId(), "REPO-D", LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 4),
                StatutReservation.CONFIRMEE, Instant.now()));

        assertThat(next.getId()).isNotNull();
    }

    private Client saveClient(String email) {
        return clientRepository.saveAndFlush(new Client(
                "Doe", "Jane", email, "PERMIS-" + email, LocalDate.of(1990, 1, 1)));
    }
}
