-- LocaDrive reservation-service schema.

CREATE TABLE clients (
    id             BIGSERIAL PRIMARY KEY,
    nom            VARCHAR(100)  NOT NULL,
    prenom         VARCHAR(100)  NOT NULL,
    email          VARCHAR(255)  NOT NULL,
    numero_permis  VARCHAR(50)   NOT NULL,
    date_naissance DATE          NOT NULL,
    CONSTRAINT clients_email_unique UNIQUE (email)
);

CREATE TABLE reservations (
    id          BIGSERIAL PRIMARY KEY,
    client_id   BIGINT        NOT NULL REFERENCES clients (id),
    vehicule_id VARCHAR(64)   NOT NULL,
    date_debut  DATE          NOT NULL,
    date_fin    DATE          NOT NULL,
    statut      VARCHAR(32)   NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT reservations_statut_check CHECK
        (statut IN ('EN_ATTENTE_VERIFICATION', 'CONFIRMEE', 'ANNULEE')),
    CONSTRAINT reservations_date_order_check CHECK (date_fin > date_debut)
);

CREATE INDEX reservations_client_id_idx ON reservations (client_id);
CREATE INDEX reservations_vehicule_id_idx ON reservations (vehicule_id, statut);

-- Database-level guarantee against double booking, even under concurrency.
-- Requires the btree_gist extension (available in standard PostgreSQL images).
CREATE EXTENSION IF NOT EXISTS btree_gist;

ALTER TABLE reservations
    ADD CONSTRAINT reservations_no_overlap EXCLUDE USING gist (
        vehicule_id WITH =,
        tsrange(date_debut::timestamp, date_fin::timestamp, '[)') WITH &&
    ) WHERE (statut <> 'ANNULEE');
