package com.localdrive.permis.repository;

import com.localdrive.permis.entity.Suspension;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SuspensionRepository extends JpaRepository<Suspension, Long> {

    List<Suspension> findByPermisNumeroPermis(String numeroPermis);
}
