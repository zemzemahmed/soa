-- ==========================================================================
-- V2 : Test data (mirrors production V2, all born 2000-01-01)
-- ==========================================================================

-- P-OK : valid, category B, 12 points, no suspension
INSERT INTO permis (numero_permis, date_naissance, categorie, date_expiration, points_restants)
VALUES ('P-OK', '2000-01-01', 'B', '2035-12-31', 12);

-- P-EXPIRE : expired since 2020-01-01
INSERT INTO permis (numero_permis, date_naissance, categorie, date_expiration, points_restants)
VALUES ('P-EXPIRE', '2000-01-01', 'B', '2020-01-01', 12);

-- P-SUSPENDU : valid but suspended (active suspension, no end date)
INSERT INTO permis (numero_permis, date_naissance, categorie, date_expiration, points_restants)
VALUES ('P-SUSPENDU', '2000-01-01', 'B', '2035-12-31', 12);

INSERT INTO suspension (numero_permis, motif, date_debut, date_fin)
VALUES ('P-SUSPENDU', 'Excès de vitesse', '2024-01-01', NULL);
