package com.localdrive.permis.service;

import com.localdrive.permis.entity.Permis;
import com.localdrive.permis.entity.Suspension;
import com.localdrive.permis.exception.PermisExpireException;
import com.localdrive.permis.exception.PermisInconnuException;
import com.localdrive.permis.repository.PermisRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class PermisService {

    private final PermisRepository permisRepository;

    public PermisService(PermisRepository permisRepository) {
        this.permisRepository = permisRepository;
    }

    /**
     * Business result of a permit verification.
     */
    public record VerificationResult(boolean valide, String categorie, LocalDate dateExpiration) {
    }

    /**
     * Business result of a driver status query.
     */
    public record StatutConducteur(int pointsRestants, List<Suspension> suspensions) {
    }

    /**
     * Verifies a driving permit following the business rules in order:
     * 1. Unknown number or mismatched birth date → PermisInconnuException
     * 2. Expired (dateExpiration before today; valid on the expiration day) → PermisExpireException
     * 3. Active suspension → valide=false
     * 4. Otherwise → valide=true
     */
    public VerificationResult verifierPermis(String numeroPermis, LocalDate dateNaissance) {
        // 1. Unknown or mismatched birth date
        Permis permis = permisRepository.findByNumeroPermis(numeroPermis)
                .orElseThrow(() -> new PermisInconnuException(numeroPermis,
                        "Permis inconnu : " + numeroPermis));

        if (!permis.getDateNaissance().equals(dateNaissance)) {
            throw new PermisInconnuException(numeroPermis,
                    "Date de naissance incorrecte pour le permis : " + numeroPermis);
        }

        // 2. Expired (the permit is still valid on its expiration day)
        LocalDate today = LocalDate.now();
        if (permis.getDateExpiration().isBefore(today)) {
            throw new PermisExpireException(numeroPermis,
                    "Permis expiré depuis le " + permis.getDateExpiration());
        }

        // 3. Active suspension → valide=false
        // Force eager loading within the transaction
        List<Suspension> suspensions = permis.getSuspensions();
        boolean hasSuspensionActive = suspensions.stream()
                .anyMatch(s -> isSuspensionActive(s, today));

        return new VerificationResult(
                !hasSuspensionActive,
                permis.getCategorie(),
                permis.getDateExpiration()
        );
    }

    /**
     * Returns the driver status (points and all suspensions).
     * Throws PermisInconnuException if the number is unknown.
     * Returns data even if the permit is expired.
     */
    public StatutConducteur obtenirStatutConducteur(String numeroPermis) {
        Permis permis = permisRepository.findByNumeroPermis(numeroPermis)
                .orElseThrow(() -> new PermisInconnuException(numeroPermis,
                        "Permis inconnu : " + numeroPermis));

        // Force eager loading within the transaction to avoid LazyInitializationException
        List<Suspension> suspensions = List.copyOf(permis.getSuspensions());
        return new StatutConducteur(permis.getPointsRestants(), suspensions);
    }

    /**
     * A suspension is active if dateDebut <= today AND (dateFin is null OR dateFin >= today).
     */
    private boolean isSuspensionActive(Suspension s, LocalDate today) {
        boolean started = !s.getDateDebut().isAfter(today);
        boolean notEnded = s.getDateFin() == null || !s.getDateFin().isBefore(today);
        return started && notEnded;
    }
}
