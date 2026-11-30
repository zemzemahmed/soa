package com.localdrive.permis.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.FetchType;
import jakarta.persistence.CascadeType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "permis")
public class Permis {

    @Id
    @Column(name = "numero_permis", nullable = false, length = 50)
    private String numeroPermis;

    @Column(name = "date_naissance", nullable = false)
    private LocalDate dateNaissance;

    @Column(name = "categorie", nullable = false, length = 10)
    private String categorie;

    @Column(name = "date_expiration", nullable = false)
    private LocalDate dateExpiration;

    @Column(name = "points_restants", nullable = false)
    private int pointsRestants;

    @OneToMany(mappedBy = "permis", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Suspension> suspensions = new ArrayList<>();

    protected Permis() {
    }

    public String getNumeroPermis() {
        return numeroPermis;
    }

    public LocalDate getDateNaissance() {
        return dateNaissance;
    }

    public String getCategorie() {
        return categorie;
    }

    public LocalDate getDateExpiration() {
        return dateExpiration;
    }

    public int getPointsRestants() {
        return pointsRestants;
    }

    public List<Suspension> getSuspensions() {
        return suspensions;
    }
}
