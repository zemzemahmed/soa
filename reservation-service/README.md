# reservation-service

LocaDrive reservation microservice. It owns its PostgreSQL database, exposes the client and
reservation REST APIs, and orchestrates two downstream services:

- `permis-service` over **SOAP** (`VerifierPermis`)
- `flotte-service` over **gRPC** (`VerifierDisponibilite`, `BloquerVehicule`)

Built with Java 17, Spring Boot 4.0.10, Flyway, Resilience4j, springdoc-openapi and Actuator.

## Architecture

```
POST /api/v1/reservations
        |
        +-- validate DTO (400)
        +-- load client                          -> 404 if missing
        +-- local overlap check (DB + exclusion) -> 409
        +-- SOAP VerifierPermis
        |      +-- faults / invalid              -> 422
        |      +-- timeout / retry / open circuit -> save EN_ATTENTE_VERIFICATION, return 202
        +-- gRPC VerifierDisponibilite           -> 404 / 409 / 503 / 504
        +-- gRPC BloquerVehicule
        +-- save CONFIRMEE                       -> 201 + Location
```

The service never calls `flotte-service` when the permit check falls back.

Transport-independent ports are `PermisClient` and `FlotteClient`. The `stub` profile installs
in-memory implementations; every other profile (including the implicit `default`) installs the
real SOAP and gRPC implementations.

## API

Base path: `/api/v1`

| Method | Path | Success | Notes |
|---|---|---|---|
| POST | `/clients` | 201 + `Location` | duplicate email -> 409 |
| GET | `/clients/{id}` | 200 | unknown -> 404 |
| GET | `/clients/{id}/reservations` | 200 | history, newest created first |
| POST | `/reservations` | 201 or 202 | 202 = pending permit verification |
| GET | `/reservations/{id}` | 200 | unknown -> 404 |
| PATCH | `/reservations/{id}` | 200 | body must be `{"statut":"ANNULEE"}` |

Error body (all non-2xx responses):

```json
{
  "timestamp": "2026-11-26T10:15:30Z",
  "status": 409,
  "message": "Vehicle V-1 is already reserved for these dates",
  "path": "/api/v1/reservations"
}
```

OpenAPI UI: `http://localhost:8080/swagger-ui.html`
Health: `http://localhost:8080/actuator/health`

## Run with the stub profile

The stub profile needs no permis-service or flotte-service. Start PostgreSQL, then the app:

```bash
docker compose up -d reservation-db

export DB_URL=jdbc:postgresql://localhost:5432/reservations
export DB_USER=reservations
export DB_PASSWORD=reservations
export SPRING_PROFILES_ACTIVE=stub
./mvnw spring-boot:run
```

On Windows PowerShell:

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/reservations'
$env:DB_USER = 'reservations'
$env:DB_PASSWORD = 'reservations'
$env:SPRING_PROFILES_ACTIVE = 'stub'
.\mvnw.cmd spring-boot:run
```

Flyway applies `V1__init.sql` on startup (including the `btree_gist` extension and the PostgreSQL
exclusion constraint that prevents concurrent double booking).

## curl examples

```bash
# Create a client
curl -i -X POST http://localhost:8080/api/v1/clients \
  -H 'Content-Type: application/json' \
  -d '{"nom":"Doe","prenom":"Jane","email":"jane@example.com","numeroPermis":"P-123","dateNaissance":"1990-01-01"}'

# Create a reservation
curl -i -X POST http://localhost:8080/api/v1/reservations \
  -H 'Content-Type: application/json' \
  -d '{"clientId":1,"vehiculeId":"V-1","dateDebut":"2026-12-01","dateFin":"2026-12-05"}'

# Read it / read the client history
curl http://localhost:8080/api/v1/reservations/1
curl http://localhost:8080/api/v1/clients/1/reservations

# Cancel it
curl -X PATCH http://localhost:8080/api/v1/reservations/1 \
  -H 'Content-Type: application/json' \
  -d '{"statut":"ANNULEE"}'
```

### Stub triggers

Use these values to exercise the demo scenarios without the real downstream services.

Permit number (`numeroPermis`):

| Value | Result |
|---|---|
| contains `EXPIRE` | SOAP `PermisExpireFault` -> 422 |
| contains `INCONNU` | SOAP `PermisInconnuFault` -> 422 |
| contains `INVALIDE` | invalid permit -> 422 |
| contains `DOWN` | outage -> retries/open circuit -> 202 `EN_ATTENTE_VERIFICATION` |
| contains `TIMEOUT` | sleeps `PERMIS_STUB_DELAY_MS` (set above 2000) -> 202 fallback |

Vehicle id (`vehiculeId`):

| Value | Result |
|---|---|
| contains `NOT_FOUND` | gRPC `NOT_FOUND` -> 404 |
| contains `UNAVAILABLE` | gRPC `FAILED_PRECONDITION` -> 409 |
| contains `DOWN` | gRPC `UNAVAILABLE` -> 503 |
| contains `TIMEOUT` | gRPC `DEADLINE_EXCEEDED` -> 504 |

To demonstrate the fallback, stop the permit service (or use a `DOWN` permit number) and post a
reservation: the response is `202 Accepted` with `statut = EN_ATTENTE_VERIFICATION`, and no gRPC
call is made.

## Configuration

| Environment variable | Default | Meaning |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/reservations` | JDBC URL |
| `DB_USER` | `reservations` | DB user |
| `DB_PASSWORD` | `reservations` | DB password |
| `SPRING_PROFILES_ACTIVE` | `default` | `stub` for in-memory downstream clients |
| `PERMIS_URL` | `http://localhost:8081/ws` | SOAP endpoint |
| `PERMIS_NAMESPACE` | `http://permis.localdrive.com/ws` | SOAP namespace |
| `PERMIS_TIMEOUT_MS` | `2000` | SOAP connect/read timeout |
| `PERMIS_STUB_DELAY_MS` | `0` | stub delay for the timeout demo |
| `FLOTTE_HOST` | `localhost` | gRPC host |
| `FLOTTE_PORT` | `9090` | gRPC port |
| `FLOTTE_DEADLINE_MS` | `2000` | deadline for each unary gRPC call |
| `FLOTTE_SERVICE_NAME` | `flotte.FlotteService` | fully qualified gRPC service name |

Resilience4j settings for the `permis` instance (timeout, exponential-backoff retry and circuit
breaker) live in `src/main/resources/application.yml`. SOAP faults are deliberately not retried
and do not open the circuit: they are client errors and map to HTTP 422.

## Docker

```bash
docker compose up --build
```

`docker-compose.yml` starts PostgreSQL with a named volume and a `pg_isready` healthcheck; the
application waits for `service_healthy` before starting. It defaults to the `stub` profile so the
stack is self-contained. For the real transports:

```bash
SPRING_PROFILES_ACTIVE=default docker compose up --build
```

The `Dockerfile` is multi-stage: Maven builds the jar on JDK 17, and a slim JRE 17 image runs it
as a non-root user.

## Downstream contracts

The final generated SOAP (JAXB from `permis.xsd`/WSDL) and gRPC (protobuf from `flotte.proto`)
classes are not checked in because the contract files have not been supplied yet. The real
transports are isolated behind the two client interfaces:

- `SoapPermisClient` uses a small DOM mapping with element names `VerifierPermis`, `numeroPermis`,
  `dateNaissance` and `valide`, and maps SOAP fault details `PermisExpireFault` /
  `PermisInconnuFault` to the corresponding exceptions.
- `GrpcFlotteClient` uses unary `byte[]` method descriptors with protobuf fields
  `1 = vehiculeId`, `2 = dateDebut`, `3 = dateFin` and response field `1 = bool`.

When the contracts arrive, replace only these two classes (plus the generated sources) — the
service, controllers, resilience policy and public API remain unchanged.

## Tests

```bash
./mvnw clean test
```

The suite contains Mockito service tests, MockMvc controller tests, Resilience4j fallback tests
and a Testcontainers PostgreSQL repository test. The Testcontainers test is skipped automatically
when Docker is unavailable.
