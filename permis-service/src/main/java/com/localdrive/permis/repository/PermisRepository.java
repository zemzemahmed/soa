package com.localdrive.permis.repository;

import com.localdrive.permis.entity.Permis;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PermisRepository extends JpaRepository<Permis, String> {

    Optional<Permis> findByNumeroPermis(String numeroPermis);
}
