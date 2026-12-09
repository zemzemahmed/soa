# gRPC (flotte-service) integration instructions

Give this to the coding model working on `flotte-service`.

---

You are working in the LocaDrive SOA repo (https://github.com/zemzemahmed/soa). The REST (`reservation-service`) and SOAP (`permis-service`) services are already merged and tested on `main`. Your job is to integrate YOUR gRPC `flotte-service` work with the existing `main` code, verify it end-to-end, and ONLY THEN push. Do not break existing services.

## Safety rules (must follow)
- NEVER force push (`--force` / `--force-with-lease`). NEVER rewrite history (no rebase, no reset --hard, no amend of pushed commits).
- Do NOT push to `main` until ALL checks below pass.
- Do not delete branches. Do not commit secrets/build output (`target/`, `.env`, IDE files, logs).
- If you hit a conflict, test failure, or unexpected error: STOP, report the exact error/output, and do not work around it blindly.

## 1) Sync with main first (required)
1. `git fetch origin`
2. Make sure you are on your gRPC branch (or create one from your current work). Do NOT work directly on `main`.
3. Bring `origin/main` into your branch safely:
   - preferred: `git merge origin/main` (normal merge, no rebase)
4. If there are merge conflicts, resolve them carefully:
   - Keep `reservation-service` and `permis-service` behavior intact.
   - Keep the existing reservation-service <-> permis-service integration working.
   - Only adapt `reservation-service` gRPC client/mapping if needed to match the FINAL `.proto` you provide (and update tests/docs accordingly).
5. After the merge, confirm the repo contains `reservation-service/`, `permis-service/`, and your `flotte-service/`.

## 2) Align gRPC contract with reservation-service (or update both sides consistently)
`reservation-service` (default profile) currently expects a gRPC flotte service with:
- Host/port config: `FLOTTE_HOST` (default `localhost`), `FLOTTE_PORT` (default `9090`)
- gRPC service name default: `flotte.FlotteService` (`FLOTTE_SERVICE_NAME`)
- Methods (current hand-written client mapping): `VerifierDisponibilite`, `BloquerVehicule`
- Request fields (wire mapping): 1=`vehiculeId` (string), 2=`dateDebut` (ISO `yyyy-MM-dd` string), 3=`dateFin` (ISO `yyyy-MM-dd` string)
- Response field: 1=boolean (`true` = available/blocked OK, `false` = unavailable/refused)

If your final `.proto` differs (package/service/method/field names/types), you MUST update the reservation-service gRPC client/mapping to match the proto and keep tests passing. Do not leave a silent mismatch.

## 3) Run existing tests first (must pass before any push)
From repo root (after merging `origin/main`):
- `cd reservation-service && ./mvnw clean test` (Windows: `.\mvnw.cmd clean test`)
  - Expected: **35 tests, 0 failures, 0 errors**
- `cd permis-service && ./mvnw clean test` (Windows: `.\mvnw.cmd clean test`)
  - Expected: **15 tests, 0 failures, 0 errors**
- Run your `flotte-service` tests/build too (report exact command + result).

If any existing reservation/permis test fails, STOP and fix/report (do not push).

## 4) End-to-end integration tests (must pass)
Start the real services (Docker or local) and verify with real HTTP/gRPC calls. Use `reservation-service` with `SPRING_PROFILES_ACTIVE=default` (real SOAP + real gRPC), with `PERMIS_URL` pointing to permis-service and flotte host/port pointing to your flotte-service.

Use seeded permis data:
- `P-OK` / `2000-01-01` (valid)
- `P-EXPIRE` / `2000-01-01` (expired)

Minimum scenarios to test and report (status + body):
1. **Happy path**: create client with `P-OK/2000-01-01`, create reservation for an available vehicle/date range => `201` and reservation `CONFIRMEE`.
2. **Vehicle unavailable/refused by flotte**: same valid permit but unavailable vehicle/date => reservation refused with the expected error status (not 201), and no false confirmation.
3. **Expired permit**: create reservation with `P-EXPIRE` => `422` (SOAP business fault mapped).
4. **Unknown permit**: unknown permit number => `422`.
5. **permis-service down** (stop permis-service): valid client reservation attempt => `202` with `statut=EN_ATTENTE_VERIFICATION` (fallback).
6. **flotte-service down/unreachable**: valid permit reservation attempt => `503` or `504` as mapped by reservation-service (not 201, not 202).
7. **Cancellation**: `PATCH /api/v1/reservations/{id}` with `{"statut":"ANNULEE"}` on an existing reservation => `200`, statut `ANNULEE`.
8. **History order**: `GET /api/v1/clients/{id}/reservations` returns newest-created reservation first (tie-break by id desc).

Also confirm:
- `GET /actuator/health` is UP for all running services.
- Swagger/OpenAPI still loads for reservation-service (`/swagger-ui.html`).
- gRPC service works for the exact vehicle IDs/date formats reservation-service sends (string vehicleId, ISO dates).

## 5) Only after everything passes
1. Show a clean summary: `git status`, branch name, commit(s), and the test results (numbers) for reservation-service, permis-service, and flotte-service.
2. Show the exact e2e results for scenarios 1-8.
3. **Clean up local test data**: stop test containers/processes and clear test DB volumes/data you created during verification (e.g. `docker compose down -v` for the test stacks you started), so no test data is left behind.
4. **Remove this instruction file before pushing**: delete `GRPC_INTEGRATION_INSTRUCTIONS.md` (and any temporary scratch files you created) so it is not left in the final pushed result.
5. Push your branch to origin (normal push, no force): `git push -u origin <your-branch>`.
6. Open a PR to `main` (or merge to `main` only if explicitly requested by the team). Do NOT force-push. Do NOT push if any required check failed.

## Report format (required)
- What you merged/changed (files).
- Test totals for reservation-service / permis-service / flotte-service.
- E2E table: scenario | expected | actual status/body | PASS/FAIL.
- Any mismatch you found between your `.proto` and reservation-service mapping, and how you resolved it.
- Explicit statement: "All required checks passed" OR "NOT pushed because <failing check>".
