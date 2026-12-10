CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE IF NOT EXISTS vehicles (
    id VARCHAR(64) PRIMARY KEY,
    registration_number VARCHAR(64) NOT NULL,
    brand VARCHAR(100) NOT NULL,
    model VARCHAR(100) NOT NULL,
    status VARCHAR(32) NOT NULL
);

CREATE TABLE IF NOT EXISTS reservation_blocks (
    reservation_id VARCHAR(128) PRIMARY KEY,
    vehicule_id VARCHAR(64) NOT NULL REFERENCES vehicles(id) ON DELETE CASCADE,
    date_debut TIMESTAMPTZ NOT NULL,
    date_fin TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_reservation_blocks_dates CHECK (date_fin > date_debut),
    CONSTRAINT excl_reservation_blocks_no_overlap EXCLUDE USING gist (
        vehicule_id WITH =,
        tstzrange(date_debut, date_fin, '[)') WITH &&
    )
);

CREATE INDEX IF NOT EXISTS idx_reservation_blocks_vehicule_id
    ON reservation_blocks (vehicule_id);

CREATE TABLE IF NOT EXISTS vehicle_positions (
    vehicule_id VARCHAR(64) PRIMARY KEY REFERENCES vehicles(id) ON DELETE CASCADE,
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    vitesse DOUBLE PRECISION NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL
);

INSERT INTO vehicles (id, registration_number, brand, model, status)
VALUES
    ('VH-101', '214-TUN-4510', 'Renault', 'Clio 5', 'AVAILABLE'),
    ('VH-102', '228-TUN-7821', 'Peugeot', '208 GT', 'AVAILABLE'),
    ('VH-103', '235-TUN-1194', 'Dacia', 'Duster', 'AVAILABLE')
ON CONFLICT (id) DO NOTHING;
