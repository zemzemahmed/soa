-- ==========================================================================
-- V2 : Données de test
-- ==========================================================================

-- P-OK : valide, catégorie B, 12 points, pas de suspension
INSERT INTO permis (numero_permis, date_naissance, categorie, date_expiration, points_restants)
VALUES ('P-OK', '2000-01-01', 'B', '2035-12-31', 12);

-- P-EXPIRE : expiré depuis 2020-01-01
INSERT INTO permis (numero_permis, date_naissance, categorie, date_expiration, points_restants)
VALUES ('P-EXPIRE', '2000-01-01', 'B', '2020-01-01', 12);

-- P-SUSPENDU : valide mais suspendu (suspension active sans date de fin)
INSERT INTO permis (numero_permis, date_naissance, categorie, date_expiration, points_restants)
VALUES ('P-SUSPENDU', '2000-01-01', 'B', '2035-12-31', 12);

INSERT INTO suspension (numero_permis, motif, date_debut, date_fin)
VALUES ('P-SUSPENDU', 'Excès de vitesse', '2024-01-01', NULL);
