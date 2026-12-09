# LocaDrive — SOA project

This repo contains the LocaDrive microservices (course project).  
Current branch state: `main` includes `reservation-service` + `permis-service` (merged and tested).

## Services

| Service | Type | Port | Status |
|---|---|---:|---|
| `reservation-service` | REST (Spring Boot) | `8080` | Implemented |
| `permis-service` | SOAP (Spring Boot / Spring-WS) | `8081` | Implemented (Maher) + fixes merged |
| `flotte-service` | gRPC (expected by reservation-service) | `9090` (default) | **Not implemented yet** (to be added by gRPC member) |

## What is done

### 1) `reservation-service` (REST)
- Spring Boot REST API for clients and reservations.
- PostgreSQL + Flyway migrations.
- Calls `permis-service` (SOAP) to verify a driving permit before confirming a reservation.
- Calls `flotte-service` (gRPC) to check/block vehicle availability (real client exists; service itself is not in this repo yet).
- Resilience on permis check (timeout/retry/circuit breaker + fallback).
- Dockerfile + `docker-compose.yml`.

**Main endpoints**
- `POST /api/v1/clients`
- `GET /api/v1/clients/{id}`
- `GET /api/v1/clients/{id}/reservations` (history, ordered by creation time desc, tie-break by id desc)
- `POST /api/v1/reservations`
- `GET /api/v1/reservations/{id}`
- `PATCH /api/v1/reservations/{id}` (cancel: `{"statut":"ANNULEE"}`)
- Swagger: `/swagger-ui.html`
- Health: `/actuator/health`

**Reservation behavior (important)**
- Valid permit + available vehicle => reservation `CONFIRMEE` (`201`).
- Permit invalid/expired/unknown (SOAP business fault) => `422`.
- `permis-service` unavailable/timeout/circuit open => reservation created as `EN_ATTENTE_VERIFICATION` (`202`, fallback).
- `flotte-service` unavailable/refusal => mapped error (`503`/`504` depending on case).
- Reservation `vehiculeId` is a `String`.

**Profiles / transport**
- `SPRING_PROFILES_ACTIVE=stub` : stub SOAP/gRPC clients (no external permis/flotte needed).
- `SPRING_PROFILES_ACTIVE=default` (or non-stub): real SOAP + real gRPC clients.

### 2) `permis-service` (SOAP)
- Contract-first SOAP service (XSD/WSDL in repo) with JAXB-generated classes.
- PostgreSQL + Flyway (schema + deterministic seed data).
- Operations:
  - `VerifierPermis(numeroPermis, dateNaissance)` -> `valide`, `categorie`, `dateExpiration`
  - `ObtenirStatutConducteur(numeroPermis)` -> `pointsRestants`, `suspensions`
- SOAP business faults: `PermisInconnuFault`, `PermisExpireFault` (returned as SOAP Client faults with detail).
- Input validation: missing/blank `numeroPermis` or invalid/missing `dateNaissance` returns SOAP Client fault (no server NPE/stack trace).
- Demo delay knob for resilience demo: `PERMIS_DELAY_MS` (default `0`).
- DOCTYPE/external-entity payloads rejected (HTTP 400 / SOAP Client fault, no XXE leak).
- Dockerfile + `docker-compose.yml`.

**SOAP endpoint / contract**
- Endpoint: `http://localhost:8081/ws`
- WSDL: `http://localhost:8081/ws/permis.wsdl`
- XSD: `http://localhost:8081/ws/permis-schema.xsd`
- Namespace: `http://permis.localdrive.com/ws`

**Seed test permits (Flyway)**
| numeroPermis | dateNaissance | categorie | dateExpiration | points | suspension |
|---|---|---|---|---:|---|
| `P-OK` | `2000-01-01` | `B` | `2035-12-31` | 12 | none |
| `P-EXPIRE` | `2000-01-01` | `B` | `2020-01-01` | 12 | none |
| `P-SUSPENDU` | `2000-01-01` | `B` | `2035-12-31` | 12 | active suspension (no end date) |

## Tests passed (verified)

### On merged `main`
- `permis-service`: **15 tests, 0 failures, 0 errors, 0 skipped** — `BUILD SUCCESS`
  - `PermisEndpointIntegrationTest` (including validation + business fault cases)
  - `DemoDelayIntegrationTest` (delay applied when configured)
  - `WsdlXsdAccessTest`
- `reservation-service`: **35 tests, 0 failures, 0 errors, 0 skipped** — `BUILD SUCCESS`

Commands:
```bash
# permis-service
cd permis-service
./mvnw clean test    # Windows: .\mvnw.cmd clean test

# reservation-service
cd reservation-service
./mvnw clean test    # Windows: .\mvnw.cmd clean test
```

## Integration already verified (local)
- `reservation-service` (default profile) + real `permis-service`:
  - valid permit (`P-OK`) passes SOAP check (reservation then fails only because flotte is absent -> `503/504`, not `202/422`)
  - expired permit -> `422`
  - unknown permit -> `422`
  - `permis-service` down -> `202 EN_ATTENTE_VERIFICATION`
  - `PERMIS_DELAY_MS=3000` -> reservation returns `202 EN_ATTENTE_VERIFICATION` (timeout fallback)

## How to run

### permis-service (local)
```bash
cd permis-service
docker compose up -d --build
# health: http://localhost:8081/actuator/health
# wsdl:   http://localhost:8081/ws/permis.wsdl
```

### reservation-service (local, stub mode)
```bash
cd reservation-service
docker compose up --build
# API:    http://localhost:8080
# health: http://localhost:8080/actuator/health
```

### reservation-service (real permis, no flotte yet)
Run `permis-service`, then start reservation-service with:
- `SPRING_PROFILES_ACTIVE=default`
- `PERMIS_URL=http://localhost:8081/ws` (or `http://host.docker.internal:8081/ws` from container)

## For the gRPC (`flotte-service`) member — contract to align with

`reservation-service` already contains a gRPC client (`default` profile). Until the official `.proto` is provided, it uses a hand-written wire mapping, so the gRPC service should align with this (or we update the client when the proto is final).

**Expected config (reservation-service):**
- `FLOTTE_HOST` (default `localhost`)
- `FLOTTE_PORT` (default `9090`)
- `FLOTTE_DEADLINE_MS` (default `2000`)
- `FLOTTE_SERVICE_NAME` (default `flotte.FlotteService`)

**Expected methods (current client mapping):**
- `VerifierDisponibilite`
- `BloquerVehicule`

**Request fields (protobuf wire, current mapping):**
- field 1 = `vehiculeId` (string)
- field 2 = `dateDebut` (string, ISO `yyyy-MM-dd`)
- field 3 = `dateFin` (string, ISO `yyyy-MM-dd`)

**Response field (current mapping):**
- field 1 = boolean result (`true` = available/blocked OK, `false` = unavailable/refused)

> If the final `.proto` differs (names/types/package), update `reservation-service` gRPC client/mapping and tests accordingly.

## Known gaps / next work
- Implement `flotte-service` (gRPC) and provide the official `.proto`.
- End-to-end test with real flotte + real permis together.
- Reservation pending-verification reconciliation (reservations left `EN_ATTENTE_VERIFICATION` when permis was unavailable) is not implemented.
- No compensation/release call to flotte if DB save fails after blocking, and cancellation does not release vehicle in flotte (current reservation-service behavior).
- Docker compose "all services together" file/network alignment (ports/names) when flotte-service is added.
