-- ==========================================================================
-- V1 : Schéma de la base permis
-- ==========================================================================

CREATE TABLE permis (
    numero_permis    VARCHAR(50)  NOT NULL,
    date_naissance   DATE         NOT NULL,
    categorie        VARCHAR(10)  NOT NULL,
    date_expiration  DATE         NOT NULL,
    points_restants  INTEGER      NOT NULL,
    CONSTRAINT pk_permis PRIMARY KEY (numero_permis)
);

CREATE TABLE suspension (
    id              BIGSERIAL    NOT NULL,
    numero_permis   VARCHAR(50)  NOT NULL,
    motif           VARCHAR(255) NOT NULL,
    date_debut      DATE         NOT NULL,
    date_fin        DATE,
    CONSTRAINT pk_suspension PRIMARY KEY (id),
    CONSTRAINT fk_suspension_permis FOREIGN KEY (numero_permis)
        REFERENCES permis (numero_permis)
);
