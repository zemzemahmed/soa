# LocaDrive — SOA project

This repo contains the LocaDrive microservices (course project).  
All three core microservices (`reservation-service`, `permis-service`, `flotte-service`) plus `gps-simulator` and `reservation-grpc-client` are integrated and verified end-to-end.

## Services

| Service | Type | Port | Status |
|---|---|---:|---|
| `reservation-service` | REST (Spring Boot) | `8080` | Implemented |
| `permis-service` | SOAP (Spring Boot / Spring-WS) | `8081` | Implemented (Maher) + fixes merged |
| `flotte-service` | gRPC (Java 25 / gRPC-Java) | `9090` | Implemented & integrated |
| `gps-simulator` | gRPC Client Streaming CLI | — | Implemented (software GPS simulator) |
| `reservation-grpc-client` | Reusable gRPC client SDK (Java 17 target) | — | Implemented |

## What is done

### 1) `reservation-service` (REST)
- Spring Boot REST API for clients and reservations.
- PostgreSQL + Flyway migrations.
- Calls `permis-service` (SOAP) to verify a driving permit before confirming a reservation.
- Calls `flotte-service` (gRPC) via stubs generated from `flotte.proto` (`com.locadrive.flotte.grpc.FlotteService`).
- Cancellation of a `CONFIRMEE` reservation calls `LibererVehicule` first before marking `ANNULEE`; failed DB persistence after `BloquerVehicule` triggers best-effort `LibererVehicule` rollback.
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

### 3) `flotte-service` (gRPC) & `gps-simulator`
- gRPC server listening on `0.0.0.0:9090` (`FLOTTE_PORT` / `FLOTTE_GRPC_BIND`), Java 25.
- Persistence mode:
  - When `DB_URL` is set (`DB_USER`, `DB_PASSWORD`), uses PostgreSQL + HikariCP + Flyway (`V1__init_flotte.sql`, `V2__add_kilometrage.sql`) with database-level `btree_gist` exclusion constraints on `(vehicule_id, tstzrange(date_debut, date_fin, '[)'))`, `reservation_id` primary-key idempotency, and `vehicle_positions` mileage/position storage.
  - When `DB_URL` is unset, automatically falls back to thread-safe in-memory repositories (unit tests & standalone local runs without Docker).
- Official contract in `flotte-service/src/main/proto/flotte.proto` (byte-identical copy in `reservation-service/src/main/proto/flotte.proto`):
  - `VerifierDisponibilite` (Unary)
  - `BloquerVehicule` (Unary, atomic per vehicle & idempotent by `reservation_id`)
  - `LibererVehicule` (Unary, idempotent block release on cancellation or rollback)
  - `EnvoyerTelemetrie` (Client Streaming from `gps-simulator`, including `double kilometrage`)
  - `SuivrePosition` (Server Streaming live updates to subscribers, including `double kilometrage`)
- Pre-seeded vehicles (both PostgreSQL Flyway seed and in-memory seed): `VH-101`, `VH-102`, `VH-103`.
- Software GPS simulator (`gps-simulator`) supports synthetic streaming and optional GPX file replay (`GPS_GPX_FILE` / `--gpx=`) using a hardened JDK XML parser (DOCTYPE/external entities disabled) computing speed and cumulative `kilometrage` from `<trkpt>` distances.
- Bundled sample route inside the `gps-simulator` Docker image: `/app/routes/sample-tunisia-route.gpx`.
- See [flotte-service/README.md](flotte-service/README.md) for detailed gRPC demos and architecture.

## Tests passed (verified)

- `permis-service`: **15 tests, 0 failures, 0 errors, 0 skipped** — `BUILD SUCCESS`
- `reservation-service`: **42 tests, 0 failures, 0 errors, 0 skipped** (Testcontainers + Mockito/MockMvc/gRPC) — `BUILD SUCCESS`
- `flotte-service`: **46 tests, 0 failures, 0 errors, 0 skipped** (includes 4 PostgreSQL Testcontainers persistence tests, skipped if Docker unavailable) — `BUILD SUCCESS`
- `gps-simulator`: **9 tests, 0 failures, 0 errors, 0 skipped** (synthetic + GPX parser/XXE/replay tests) — `BUILD SUCCESS`
- `reservation-grpc-client`: **10 tests, 0 failures, 0 errors, 0 skipped** — `BUILD SUCCESS`

Commands:
```bash
# permis-service (JDK 17)
cd permis-service
./mvnw clean test    # Windows: .\mvnw.cmd clean test

# reservation-service (JDK 17 + Docker for Testcontainers)
cd reservation-service
./mvnw clean test    # Windows: .\mvnw.cmd clean test

# gRPC modules (flotte-service, gps-simulator, reservation-grpc-client)
mvn clean test
```

## Integration verified (Docker Compose, `SPRING_PROFILES_ACTIVE=default`)
- Full stack (`permis-db`, `permis-service`, `reservation-db`, `flotte-db`, `flotte-service`, `reservation-service`) running on `reservation-net`:
  - Valid permit (`P-OK`) + available vehicle (`VH-101`) => `201 CONFIRMEE`
  - Overlapping reservation on same vehicle => `409 Conflict`; back-to-back period => `201 CONFIRMEE`
  - Cancellation of `CONFIRMEE` reservation (`PATCH /api/v1/reservations/{id}`) => `200 ANNULEE`, releases `flotte-service` block, and allows rebooking same vehicle/dates (`201`); duplicate cancellation => idempotent `200 ANNULEE`
  - Unknown vehicle (`VH-999`) => `404`; expired / unknown permit => `422`
  - `permis-service` down => `202 EN_ATTENTE_VERIFICATION` (fallback); cancelling it returns `200` without calling `flotte-service`
  - `flotte-service` down => `504` (`DEADLINE_EXCEEDED`) on create and on cancel of a `CONFIRMEE` reservation (reservation stays `CONFIRMEE`)
  - `flotte-service` restart with `flotte-db` PostgreSQL persistence => existing blocks and latest telemetry positions survive container restart
  - History order `GET /api/v1/clients/{id}/reservations` => newest first
  - `gps-simulator` container => streams telemetry (with `kilometrage` & optional GPX replay) to `flotte-service:9090` over `reservation-net`, live-tracked by `TrackingClientApplication`

## How to run

> **Official Compose entrypoint:** Use the **root [`docker-compose.yml`](docker-compose.yml)** to start the integrated LocaDrive system (`permis-db`, `permis-service`, `reservation-db`, `flotte-db`, `flotte-service`, `reservation-service`, plus optional `gps-simulator` under profile `simulator`).  
> Service-level files `permis-service/docker-compose.yml` and `reservation-service/docker-compose.yml` are standalone development definitions (`reservation-service/docker-compose.yml` defaults to `SPRING_PROFILES_ACTIVE=stub`) and should not be mixed with the integrated stack.

### Full stack (Docker Compose on `reservation-net`)
```bash
docker compose up -d --build
# reservation-service API: http://localhost:8080 (override with RESERVATION_HOST_PORT=8088 if 8080 is in use)
# reservation-service health: http://localhost:8080/actuator/health
# reservation-service Swagger: http://localhost:8080/swagger-ui.html
# permis-service health/WSDL: http://localhost:8081/actuator/health , http://localhost:8081/ws/permis.wsdl
# flotte-service gRPC: localhost:9090 (backed by PostgreSQL flotte-db on port 5434)
```

Run the software GPS simulator container on `reservation-net`:
```bash
# Synthetic trajectory:
docker compose --profile simulator run --rm gps-simulator

# GPX route replay using bundled Tunisia sample route:
GPS_GPX_FILE=/app/routes/sample-tunisia-route.gpx GPS_INTERVAL_MS=500 docker compose --profile simulator run --rm gps-simulator
```

Stop and clean up containers and volumes:
```bash
docker compose --profile simulator down -v
```

### Individual services (local)
```bash
cd permis-service && docker compose up -d --build
cd reservation-service && docker compose up --build
mvn -pl flotte-service exec:java
```

## gRPC Contract (`flotte.proto`)

`reservation-service` uses generated stubs from `reservation-service/src/main/proto/flotte.proto` (matching `flotte-service/src/main/proto/flotte.proto`):

- `FLOTTE_HOST` (default `localhost`, Docker: `flotte-service`)
- `FLOTTE_PORT` (default `9090`)
- `FLOTTE_DEADLINE_MS` (default `2000`)
- `FLOTTE_SERVICE_NAME` (`com.locadrive.flotte.grpc.FlotteService`)
- Unary RPCs used by `reservation-service`:
  - `VerifierDisponibilite(vehicule_id, date_debut, date_fin)` -> `(vehicule_id, disponible, message)`
  - `BloquerVehicule(vehicule_id, date_debut, date_fin, reservation_id)` -> `(success, message)`
  - `LibererVehicule(vehicule_id, date_debut, date_fin, reservation_id)` -> `(success, message, blocs_liberes)`
- Telemetry fields (`TelemetrieRequest` / `PositionResponse`): `vehicule_id`, `latitude`, `longitude`, `vitesse`, `timestamp`, `kilometrage`.

## Known notes
- Reservation pending-verification reconciliation (`EN_ATTENTE_VERIFICATION` when `permis-service` was unavailable) is not implemented.
- Both `reservation-service` (`GrpcFlotteClient`) and `reservation-grpc-client` (`ReservationFlotteGrpcClient`, standalone reusable Java 17 client module) provide typed gRPC clients for `flotte.proto`; `reservation-service` currently uses its own Spring-managed `GrpcFlotteClient`.
