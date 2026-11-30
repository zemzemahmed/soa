package com.localdrive.reservation.service;

import com.localdrive.reservation.dto.ClientCreateRequest;
import com.localdrive.reservation.dto.ClientResponse;
import com.localdrive.reservation.dto.ReservationResponse;
import com.localdrive.reservation.entity.Client;
import com.localdrive.reservation.exception.ClientNotFoundException;
import com.localdrive.reservation.exception.EmailAlreadyExistsException;
import com.localdrive.reservation.repository.ClientRepository;
import com.localdrive.reservation.repository.ReservationRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class ClientService {

    private final ClientRepository clientRepository;
    private final ReservationRepository reservationRepository;

    public ClientService(ClientRepository clientRepository, ReservationRepository reservationRepository) {
        this.clientRepository = clientRepository;
        this.reservationRepository = reservationRepository;
    }

    @Transactional
    public ClientResponse create(ClientCreateRequest request) {
        Client client = new Client(
                request.nom(), request.prenom(), request.email(),
                request.numeroPermis(), request.dateNaissance());
        try {
            return ClientResponse.from(clientRepository.saveAndFlush(client));
        } catch (DataIntegrityViolationException ex) {
            throw new EmailAlreadyExistsException(request.email());
        }
    }

    public ClientResponse get(Long id) {
        return ClientResponse.from(findClient(id));
    }

    public List<ReservationResponse> history(Long id) {
        findClient(id); // ensures a 404 for unknown clients, even with no reservations
        return reservationRepository.findByClientIdOrderByCreatedAtDescIdDesc(id).stream()
                .map(ReservationResponse::from)
                .toList();
    }

    private Client findClient(Long id) {
        return clientRepository.findById(id).orElseThrow(() -> new ClientNotFoundException(id));
    }
}
