# Requêtes SOAP – Postman / SoapUI

Ce dossier contient les requêtes XML prêtes à l'emploi pour tester
`permis-service` depuis Postman ou SoapUI.

## Configuration

| Paramètre        | Valeur                                |
|-------------------|---------------------------------------|
| URL               | `http://localhost:8081/ws`           |
| Content-Type      | `text/xml;charset=UTF-8`            |
| WSDL              | `http://localhost:8081/ws/permis.wsdl`         |
| XSD               | `http://localhost:8081/ws/permis-schema.xsd`   |

## Requêtes disponibles

### VerifierPermis (SOAPAction: `VerifierPermis`)

| Fichier                              | Scénario                        | Réponse attendue          |
|--------------------------------------|---------------------------------|---------------------------|
| `VerifierPermis-OK.xml`              | Permis valide                   | HTTP 200, valide=true     |
| `VerifierPermis-Suspendu.xml`        | Permis suspendu                 | HTTP 200, valide=false    |
| `VerifierPermis-Expire.xml`          | Permis expiré                   | HTTP 500, PermisExpireFault  |
| `VerifierPermis-Inconnu.xml`         | Numéro inconnu                  | HTTP 500, PermisInconnuFault |
| `VerifierPermis-MauvaiseDOB.xml`     | Mauvaise date de naissance      | HTTP 500, PermisInconnuFault |

### ObtenirStatutConducteur (SOAPAction: `ObtenirStatutConducteur`)

| Fichier                                      | Scénario         | Réponse attendue           |
|-----------------------------------------------|------------------|----------------------------|
| `ObtenirStatutConducteur-Suspendu.xml`       | Permis suspendu  | HTTP 200, 12 pts, 1 susp. |
| `ObtenirStatutConducteur-Inconnu.xml`        | Numéro inconnu   | HTTP 500, PermisInconnuFault |
