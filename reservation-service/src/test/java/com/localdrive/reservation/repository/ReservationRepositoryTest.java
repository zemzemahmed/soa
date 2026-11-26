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
        assertThat(reservationRepository.findByClientIdOrderByDateDebutDesc(client.getId()))
                .extracting(Reservation::getVehiculeId).containsExactly("REPO-A");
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
