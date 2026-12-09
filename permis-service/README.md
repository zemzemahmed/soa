# permis-service

Micro-service SOAP de vérification des permis de conduire pour l'application
**LocaDrive**. Il simule une autorité de délivrance des permis et expose deux
opérations SOAP 1.1 sur une base PostgreSQL.

## Table des matières

- [Architecture](#architecture)
- [Opérations SOAP](#opérations-soap)
- [Prérequis](#prérequis)
- [Lancement local (Windows)](#lancement-local-windows)
- [URLs](#urls)
- [Tests automatiques](#tests-automatiques)
- [Requêtes SOAP manuelles](#requêtes-soap-manuelles)
- [Docker](#docker)
- [Intégration avec reservation-service](#intégration-avec-reservation-service)
- [Résultats de l'intégration (étape 9)](#résultats-de-lintégration-étape-9)
- [Limitations connues](#limitations-connues)

---

## Architecture

```
┌────────────────────────┐  SOAP 1.1   ┌──────────────────────┐
│  reservation-service   │ ──────────► │   permis-service     │
│  (port 8080)           │  :8081/ws   │   (port 8081)        │
└────────────────────────┘             └──────────┬───────────┘
                                                  │ JPA / Flyway
                                            ┌─────▼──────┐
                                            │ PostgreSQL  │
                                            │ DB: permis  │
                                            └────────────┘
```

- **Spring Boot 4.0.10** / Spring-WS 5 / JAXB (Jakarta)
- **Flyway** pour les migrations (V1 schéma, V2 données de test)
- **Hibernate** en mode `validate` (le schéma est géré par Flyway)
- **Namespace** : `http://permis.localdrive.com/ws`

## Opérations SOAP

### VerifierPermis

Vérifie la validité d'un permis à partir de son numéro et de la date de
naissance du titulaire.

| Champ requête   | Type       | Description                     |
|-----------------|------------|---------------------------------|
| `numeroPermis`  | `string`   | Numéro du permis (ex. `P-OK`)  |
| `dateNaissance` | `date`     | Date de naissance (AAAA-MM-JJ) |

| Champ réponse      | Type       | Description                                |
|--------------------|------------|--------------------------------------------|
| `valide`           | `boolean`  | `true` si le permis est valide             |
| `categorie`        | `string`   | Catégorie du permis (ex. `B`)              |
| `dateExpiration`   | `date`     | Date d'expiration                          |

**Erreurs SOAP Fault (faultcode `Client`)** :
- `PermisInconnuFault` — numéro inconnu ou date de naissance incorrecte
- `PermisExpireFault` — permis expiré

### ObtenirStatutConducteur

Retourne le nombre de points et les suspensions d'un conducteur.

| Champ requête   | Type     |
|-----------------|----------|
| `numeroPermis`  | `string` |

| Champ réponse      | Type            | Description                   |
|--------------------|-----------------|-------------------------------|
| `points`           | `int`           | Points restants               |
| `suspensions`      | `Suspension[]`  | Liste des suspensions         |
| ↳ `dateDebut`      | `date`          | Début de la suspension        |
| ↳ `dateFin`        | `date`          | Fin de la suspension          |
| ↳ `motif`          | `string`        | Motif de la suspension        |

**Erreur SOAP Fault** : `PermisInconnuFault` si le numéro est inconnu.

## Prérequis

- **Java 17** (JDK)
- **PostgreSQL 16** (ou compatible) en écoute sur `localhost:5432`
- **Maven Wrapper** inclus (`mvnw.cmd`) — pas besoin d'installer Maven

## Lancement local (Windows)

### 1. Créer la base de données

```powershell
# Avec psql (adapter le chemin si nécessaire)
& "C:\Program Files\PostgreSQL\16\bin\psql.exe" -U postgres -c "CREATE USER permis WITH PASSWORD 'permis';"
& "C:\Program Files\PostgreSQL\16\bin\psql.exe" -U postgres -c "CREATE DATABASE permis OWNER permis;"
```

### 2. Compiler

```powershell
.\mvnw.cmd clean package -DskipTests
```

### 3. Lancer le service

```powershell
.\mvnw.cmd spring-boot:run
```

Le service démarre sur **http://localhost:8081**. Flyway applique automatiquement
les migrations (schéma + données de test).

**Variables d'environnement optionnelles** :

| Variable       | Valeur par défaut                              |
|----------------|------------------------------------------------|
| `DB_URL`       | `jdbc:postgresql://localhost:5432/permis`       |
| `DB_USER`      | `permis`                                        |
| `DB_PASSWORD`  | `permis`                                        |
| `SERVER_PORT`  | `8081`                                          |
| `PERMIS_DELAY_MS` | `0` (delai artificiel avant reponse, ms)      |

## URLs

| Ressource | URL                                            |
|-----------|------------------------------------------------|
| WSDL      | http://localhost:8081/ws/permis.wsdl            |
| XSD       | http://localhost:8081/ws/permis-schema.xsd      |
| Endpoint  | http://localhost:8081/ws                        |
| Health    | http://localhost:8081/actuator/health           |

## Tests automatiques

Les tests utilisent une base **H2 en mémoire** (`application-test.yml`) avec
des migrations séparées (`src/test/resources/db/test-migration/`). Ils ne
touchent pas la base PostgreSQL locale.

```powershell
.\mvnw.cmd clean test
```

**9 tests** :
- `PermisEndpointIntegrationTest` (7 tests) — VerifierPermis (valide, suspendu,
  expiré, inconnu, mauvaise DOB) et ObtenirStatutConducteur (succès, inconnu).
  Vérifie les SOAP Faults : faultcode `Client`, élément `detail`, namespace et
  contenu.
- `WsdlXsdAccessTest` (2 tests) — accès HTTP au WSDL et au XSD via un serveur
  embarqué sur port aléatoire.

## Requêtes SOAP manuelles

Le dossier [`soap-requests/`](soap-requests/) contient 7 requêtes XML prêtes
pour **Postman** ou **SoapUI**. Voir [`soap-requests/README.md`](soap-requests/README.md)
pour la configuration et les résultats attendus.

**Exemple avec curl** (PowerShell 5.1) :

```powershell
$body = @'
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                  xmlns:ws="http://permis.localdrive.com/ws">
  <soapenv:Body>
    <ws:VerifierPermis>
      <ws:numeroPermis>P-OK</ws:numeroPermis>
      <ws:dateNaissance>2000-01-01</ws:dateNaissance>
    </ws:VerifierPermis>
  </soapenv:Body>
</soapenv:Envelope>
'@
Invoke-WebRequest -Uri http://localhost:8081/ws -Method POST `
  -ContentType "text/xml;charset=UTF-8" `
  -Headers @{ SOAPAction = "VerifierPermis" } `
  -Body $body -UseBasicParsing | Select-Object StatusCode, Content
```

## Docker

### Construction de l'image

```powershell
docker build -t locadrive/permis-service .
```

Le `Dockerfile` est un **multi-stage build** :
1. **Build** (`eclipse-temurin:17-jdk-jammy`) : compile avec le Maven Wrapper
2. **Runtime** (`eclipse-temurin:17-jre-jammy`) : exécute le JAR en tant
   qu'utilisateur non root (`appuser`)

### Lancement avec Docker Compose (permis-service seul)

```powershell
# Depuis le dossier permis-service/
docker compose up -d --build
```

Cela démarre :
- **permis-db** : PostgreSQL 16 Alpine (port `5433` sur l'hôte pour éviter les
  conflits avec un PostgreSQL local)
- **permis-service** : le service SOAP (port `8081`)

Le healthcheck de `permis-service` utilise `curl` (présent dans l'image Ubuntu
Jammy) pour interroger `/actuator/health`. Le service attend que `permis-db`
soit healthy (`depends_on` avec `service_healthy`).

### Fusion avec le Compose de reservation-service

Les deux fichiers Compose déclarent le même réseau `reservation-net`. Le
contexte de build de `permis-service` utilise le chemin `../permis-service`,
qui se résout correctement que le Compose soit lancé seul ou fusionné (les
chemins relatifs sont résolus depuis le répertoire du premier fichier `-f`).

Pour lancer les deux services ensemble avec le **vrai client SOAP** (profil
`default`), utilisez :

```powershell
# Depuis le dossier parent (c:\verification\soa\)
$env:SPRING_PROFILES_ACTIVE = "default"
docker compose `
  -f reservation-service/docker-compose.yml `
  -f permis-service/docker-compose.yml `
  up -d --build
```

> **Important** : par défaut, le Compose de `reservation-service` active le
> profil `stub` (`SPRING_PROFILES_ACTIVE: stub`), qui utilise un client de
> permis bouchonné. La variable `$env:SPRING_PROFILES_ACTIVE = "default"`
> ci-dessus remplace la valeur `${SPRING_PROFILES_ACTIVE:-stub}` déclarée dans
> son Compose, afin d'utiliser le vrai transport SOAP vers `permis-service`.
>
> Vous pouvez aussi créer un fichier `.env` dans le dossier parent ou un
> override Compose :
> ```yaml
> # docker-compose.override.yml (dans reservation-service/)
> services:
>   reservation-service:
>     environment:
>       SPRING_PROFILES_ACTIVE: default
> ```

L'URL interne du service permis est déjà configurée dans le Compose de
reservation-service : `PERMIS_URL: http://permis-service:8081/ws`.

## Intégration avec reservation-service

### Lancement local (deux terminaux)

**Terminal 1 — permis-service** (sans variables `DB_*` ni `SPRING_*` héritées) :
```powershell
cd C:\verification\soa\permis-service
.\mvnw.cmd spring-boot:run
```

**Terminal 2 — reservation-service** :
```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5432/reservations"
$env:DB_USER = "reservations"
$env:DB_PASSWORD = "reservations"
$env:SPRING_PROFILES_ACTIVE = "default"
$env:PERMIS_URL = "http://localhost:8081/ws"
cd C:\verification\soa\reservation-service
.\mvnw.cmd spring-boot:run
```

### Résultats de l'intégration (étape 9)

Les 6 cas suivants ont été testés en local entre `reservation-service`
(port 8080) et `permis-service` (port 8081) :

| Cas | Scénario                              | HTTP | Résultat                      |
|-----|---------------------------------------|------|-------------------------------|
| A   | P-EXPIRE, né le 2000-01-01            | 422  | PermisExpireFault → rejeté    |
| B   | P-INCONNU, né le 2000-01-01           | 422  | PermisInconnuFault → rejeté   |
| C   | P-SUSPENDU, né le 2000-01-01          | 422  | valide=false → invalide       |
| D   | P-OK, mauvaise DOB (1999-01-01)       | 422  | PermisInconnuFault → rejeté   |
| E   | P-OK correct, flotte-service absent   | 503  | Permis valide, flotte KO      |
| F   | P-OK correct, permis-service arrêté   | 202  | EN_ATTENTE_VERIFICATION       |

**Preuves** :
- Les messages TRACE (`org.springframework.ws.server.MessageTracing`) ont
  confirmé que `permis-service` a bien reçu et répondu aux requêtes SOAP des
  cas A à E.
- Le cas F confirme le comportement de dégradation gracieuse : lorsque
  `permis-service` est injoignable, `reservation-service` accepte la
  réservation avec le statut `EN_ATTENTE_VERIFICATION` (HTTP 202).

## Limitations connues

> **La liaison REST → SOAP entre reservation-service et permis-service est
> validée.** Les cas A à F ci-dessus prouvent que les SOAP Faults, les réponses
> normales et le mode dégradé fonctionnent correctement.

> **Le scénario complet avec HTTP 201 (réservation confirmée) n'a pas été
> testé**, car il nécessite `flotte-service` (gRPC, port 9090) qui n'est pas
> encore implémenté. Le cas E (HTTP 503) montre le point d'arrêt actuel :
> le permis est vérifié avec succès, mais l'appel à la flotte échoue.

Autres limitations :
- Le healthcheck Docker de `permis-service` utilise `curl`, qui est présent dans
  `eclipse-temurin:17-jre-jammy` (Ubuntu). Si l'image de base change, il faudra
  adapter le healthcheck.
- **Docker n'a pas été testé** sur cette machine (voir ci-dessous).
- Les données insérées par `V2__test_data.sql` sont destinées au développement
  et aux tests. En production, supprimez ou adaptez cette migration.

## Structure du projet

```
permis-service/
├── Dockerfile                     # Multi-stage build (JDK 17 → JRE 17)
├── .dockerignore
├── docker-compose.yml             # permis-service + permis-db
├── pom.xml
├── mvnw / mvnw.cmd               # Maven Wrapper
├── src/
│   ├── main/
│   │   ├── java/com/localdrive/permis/
│   │   │   ├── PermisServiceApplication.java
│   │   │   ├── config/
│   │   │   │   ├── WebServiceConfig.java
│   │   │   │   └── DetailSoapFaultExceptionResolver.java
│   │   │   ├── endpoint/PermisEndpoint.java
│   │   │   ├── entity/Permis.java
│   │   │   ├── entity/Suspension.java
│   │   │   ├── exception/PermisExpireException.java
│   │   │   ├── exception/PermisInconnuException.java
│   │   │   ├── repository/PermisRepository.java
│   │   │   ├── repository/SuspensionRepository.java
│   │   │   └── service/PermisService.java
│   │   └── resources/
│   │       ├── application.yml
│   │       ├── permis.xsd
│   │       └── db/migration/
│   │           ├── V1__create_schema.sql
│   │           └── V2__test_data.sql
│   └── test/
│       ├── java/com/localdrive/permis/endpoint/
│       │   ├── PermisEndpointIntegrationTest.java
│       │   └── WsdlXsdAccessTest.java
│       └── resources/
│           ├── application-test.yml
│           └── db/test-migration/
│               ├── V1__create_schema.sql
│               └── V2__test_data.sql
└── soap-requests/                 # Requêtes XML pour Postman / SoapUI
    ├── README.md
    ├── VerifierPermis-OK.xml
    ├── VerifierPermis-Suspendu.xml
    ├── VerifierPermis-Expire.xml
    ├── VerifierPermis-Inconnu.xml
    ├── VerifierPermis-MauvaiseDOB.xml
    ├── ObtenirStatutConducteur-Suspendu.xml
    └── ObtenirStatutConducteur-Inconnu.xml
```
