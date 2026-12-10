# LocaDrive – Architecture gRPC

Implémentation Java 25 / Maven complète et autonome de l'architecture gRPC du projet **LocaDrive** (`flotte-service`, `gps-simulator`, `reservation-grpc-client`).

Ce dépôt couvre exclusivement la couche gRPC :
- Serveur gRPC central dans `flotte-service` (5 RPCs : Unary `VerifierDisponibilite`, `BloquerVehicule`, `LibererVehicule`, Client Streaming `EnvoyerTelemetrie`, Server Streaming `SuivrePosition`).
- Contrat Protocol Buffers (`flotte-service/src/main/proto/flotte.proto`, avec champ `double kilometrage`).
- Client gRPC réutilisable `reservation-grpc-client` (cible Java 17) ; noter que `reservation-service` embarque également sa propre implémentation `GrpcFlotteClient` générée depuis le même `.proto`.
- Simulateur GPS logiciel `gps-simulator` (sans matériel physique), avec mode synthétique et replay GPX sécurisé (`GPS_GPX_FILE` / `--gpx=`).
- Double mode de persistance dans `flotte-service` : **PostgreSQL + Flyway + `btree_gist`** lorsque `DB_URL` est défini (`flotte-db` dans Docker Compose), avec repli automatique vers les dépôts en mémoire thread-safe lorsque `DB_URL` est absent (tests unitaires et exécution locale sans Docker).

---

## 1. Architecture globale

```text
                  reservation-service
                          |
                     gRPC Client
                     (Unary RPC)
                          |
                          v
                   flotte-service (gRPC Server :9090)
                          |
               +----------+-----------+
               |                      |
               v                      v
         Vehicle Logic         GPS Telemetry Hub
               |                      ^
               v                      |
          In-Memory             Client Streaming
         Repositories           (gps-simulator)
                                      |
                                      v
                              Server Streaming
                                      |
                                      v
                            Tracking Test Client
```

### Patterns gRPC démontrés
1. **Unary RPC** :
   - `VerifierDisponibilite(DisponibiliteRequest) -> DisponibiliteResponse`
   - `BloquerVehicule(BloquerVehiculeRequest) -> BloquerVehiculeResponse` (atomique & idempotent par `reservation_id`)
   - `LibererVehicule(LibererVehiculeRequest) -> LibererVehiculeResponse` (libération idempotente lors d'une annulation ou compensation)
2. **Client Streaming RPC** :
   - `EnvoyerTelemetrie(stream TelemetrieRequest) -> TelemetrieResponse` (coordonnées + `vitesse` + `kilometrage`)
3. **Server Streaming RPC** :
   - `SuivrePosition(SuivrePositionRequest) -> stream PositionResponse` (incluant `kilometrage`)

---

## 2. Structure du projet

```text
SOA_PROJECT/ (com.locadrive:locadrive-grpc)
├── pom.xml                                        # Parent Maven multi-modules (Java 25, gRPC 1.86.0, Protobuf 3.25.9, JUnit 5.14.5)
├── flotte-service/
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── proto/flotte.proto                 # Contrat Protocol Buffers & service FlotteService
│       │   ├── java/com/locadrive/flotte/
│       │   │   ├── FlotteServerApplication.java   # Point d'entrée serveur gRPC (port par défaut : 9090)
│       │   │   ├── client/TrackingClientApplication.java # Client CLI de suivi GPS (Server Streaming)
│       │   │   ├── exception/                     # Exceptions métier
│       │   │   ├── grpc/                          # FlotteServiceImpl & FlotteExceptionMapper
│       │   │   ├── model/                         # Vehicle, VehicleStatus, ReservationBlock, VehiclePosition
│       │   │   ├── repository/                    # Interfaces, InMemory* & Jdbc* + FlotteDataSourceFactory
│       │   │   ├── server/FlotteGrpcServer.java   # Cycle de vie serveur Netty gRPC + sélection JDBC/InMemory
│       │   │   └── service/                       # VehicleReservationService, TelemetryService, TelemetryHub, DateTimeParser
│       │   └── resources/
│       │       ├── db/migration/                  # Migrations Flyway (V1__init_flotte.sql, V2__add_kilometrage.sql)
│       │       └── logback.xml
│       └── test/java/com/locadrive/flotte/        # Tests unitaires, InProcess, TCP & Testcontainers PostgreSQL
├── gps-simulator/
│   ├── pom.xml
│   ├── Dockerfile                                 # Embarque /app/routes/sample-tunisia-route.gpx
│   └── src/
│       ├── main/java/com/locadrive/simulator/     # GpsSimulator, GpxRouteReader, GeoDistance, GpsSimulatorApplication
│       ├── main/resources/sample-tunisia-route.gpx
│       └── test/java/com/locadrive/simulator/     # Tests JUnit 5 du simulateur et du lecteur GPX
├── reservation-grpc-client/
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/locadrive/reservation/client/
│       │   ├── ReservationFlotteGrpcClient.java   # Client gRPC réutilisable (deadlines, erreurs, shutdown)
│       │   ├── FlotteGrpcClientConfig.java        # Configuration hôte/port/deadlines
│       │   ├── FlotteClientException.java         # Mapping typé des statuts gRPC
│       │   └── demo/ReservationClientDemo.java    # Démonstration A en ligne de commande
│       └── test/java/com/locadrive/reservation/client/ # Tests client (erreurs, deadlines, non-retry)
└── README.md
```

---

## 3. Prérequis

- **JDK 25** pour `flotte-service` et `gps-simulator` (cible Java 17 pour `reservation-grpc-client`).
- **Apache Maven 3.9.6+**.
- **Docker** (optionnel pour le développement gRPC local, utilisé pour exécuter la stack SOA complète sur `reservation-net`).

---

## 4. Compilation et tests

Compiler tous les modules et générer les classes Java depuis `flotte.proto` :

```bash
mvn clean compile
```

Exécuter toute la suite de tests JUnit 5 gRPC (65 tests : **46** dans `flotte-service` dont 4 tests PostgreSQL Testcontainers ignorés si Docker est absent, **9** dans `gps-simulator`, **10** dans `reservation-grpc-client`) :

```bash
mvn test
```

Construire et installer les artefacts dans le dépôt Maven local (`~/.m2/repository`, requis pour importer `reservation-grpc-client` dans `reservation-service`) :

```bash
mvn clean install
```

### Véhicules préchargés en mémoire
Au démarrage de `flotte-service`, trois véhicules opérationnels (`AVAILABLE`) sont créés :
- `VH-101` (Renault Clio 5 — `214-TUN-4510`)
- `VH-102` (Peugeot 208 GT — `228-TUN-7821`)
- `VH-103` (Dacia Duster — `235-TUN-1194`)

---

## 5. Démonstrations pas à pas

Toutes les démonstrations supposent d'abord d'avoir compilé le projet (`mvn compile`).

### Étape commune : démarrer le serveur gRPC (`Terminal 1`)

```bash
mvn -pl flotte-service exec:java
```

Le serveur écoute par défaut sur `0.0.0.0:9090` (configurable via `--port=`, `FLOTTE_PORT`, `FLOTTE_GRPC_PORT` et `FLOTTE_GRPC_BIND`). Pour choisir un autre port :

```bash
mvn -pl flotte-service exec:java "-Dexec.args=--port=9091"
```

---

### Démonstration A : Réservation de véhicule (`Unary RPC`)

Dans un **Terminal 2**, exécuter le client de démonstration :

```bash
mvn -pl reservation-grpc-client exec:java
```

Ce scénario vérifie successivement :
1. `VerifierDisponibilite` pour `VH-101` (`2026-12-20` -> `2026-12-23`) -> `disponible = true`.
2. `BloquerVehicule` avec `RES-DEMO-001` -> `success = true`.
3. Rejeu idempotent de `BloquerVehicule` avec le même `RES-DEMO-001` -> `success = true`.
4. `VerifierDisponibilite` sur une période chevauchante (`2026-12-21` -> `2026-12-24`) -> `disponible = false`.
5. Tentative de blocage chevauchant (`RES-DEMO-002`) -> rejet gRPC `FAILED_PRECONDITION`.

---

### Démonstration B : Simulation GPS (`Client Streaming RPC`)

Dans un **Terminal 2**, lancer le simulateur GPS logiciel (15 mesures espacées de 1 seconde par défaut) :

```bash
mvn -pl gps-simulator exec:java "-Dexec.args=--vehicle=VH-102 --count=10 --interval=1000"
```

Options disponibles pour `gps-simulator` :
- `--host=localhost` / `--port=9090` (`FLOTTE_HOST` / `FLOTTE_PORT`)
- `--vehicles=VH-101,VH-102` (`GPS_VEHICLES`, simulation simultanée de plusieurs véhicules)
- `--count=15` (`GPS_COUNT`, nombre de mesures en mode synthétique)
- `--interval=1000` (`GPS_INTERVAL_MS`, intervalle en ms)
- `--lat=35.6781` / `--lon=10.0963` / `--speed=52.0`
- `--gpx=<chemin.gpx>` (`GPS_GPX_FILE`) : active le mode replay GPX (lecteur XML JDK durci sans DOCTYPE/entités externes, calcul de vitesse et de `kilometrage` cumulé entre points `<trkpt>`).

Exemple de replay GPX en local et en Docker :
```bash
mvn -pl gps-simulator exec:java "-Dexec.args=--vehicle=VH-102 --interval=500 --gpx=gps-simulator/src/main/resources/sample-tunisia-route.gpx"

# Via Docker Compose (route embarquee dans /app/routes/sample-tunisia-route.gpx) :
GPS_GPX_FILE=/app/routes/sample-tunisia-route.gpx GPS_INTERVAL_MS=500 docker compose --profile simulator run --rm gps-simulator
```

Le terminal affiche chaque mesure envoyée ainsi que le résumé final renvoyé par le serveur (`success`, `nombreMesuresRecues`, `message`).

---

### Démonstration C : Suivi de position en temps réel (`Server Streaming RPC`)

1. Dans un **Terminal 2**, démarrer le client de suivi abonné au véhicule `VH-102` :

```bash
mvn -pl flotte-service exec:java "-Dexec.mainClass=com.locadrive.flotte.client.TrackingClientApplication" "-Dexec.args=--vehicle=VH-102"
```

*(Option `--max=N` disponible pour quitter automatiquement après `N` mises à jour.)*

2. Dans un **Terminal 3**, lancer le simulateur GPS pour `VH-102` :

```bash
mvn -pl gps-simulator exec:java "-Dexec.args=--vehicle=VH-102 --count=10 --interval=1000"
```

Le Terminal 2 affiche immédiatement la dernière position connue (si disponible), puis chaque nouvelle coordonnée reçue en direct via `SuivrePosition`.

---

## 6. Gestion des erreurs et deadlines gRPC

| Situation | Statut gRPC |
|---|---|
| Véhicule inexistant | `NOT_FOUND` |
| Requête invalide (champs vides, plage de dates ou coordonnées GPS invalides) | `INVALID_ARGUMENT` |
| Véhicule non blocable (chevauchement, maintenance, conflit d'ID réservation) | `FAILED_PRECONDITION` |
| Véhicule indisponible lors de `VerifierDisponibilite` | Réponse normale `OK` avec `disponible = false` |
| Deadline dépassée | `DEADLINE_EXCEEDED` |
| Serveur indisponible | `UNAVAILABLE` |
| Erreur serveur inattendue | `INTERNAL` |

- `ReservationFlotteGrpcClient` configure une deadline sur chaque appel gRPC et désactive les retries automatiques (`disableRetry()`) afin de ne jamais réessayer silencieusement une opération de blocage.
- Les chevauchements suivent la règle : `newStart < existingEnd AND newEnd > existingStart` sous verrou par véhicule (`ReentrantLock`).

---

## 7. Intégration future avec `reservation-service` et PostgreSQL

### Importer `reservation-grpc-client` dans `reservation-service`
Après avoir exécuté `mvn clean install`, ajouter dans le `pom.xml` de `reservation-service` :

```xml
<dependency>
    <groupId>com.locadrive</groupId>
    <artifactId>reservation-grpc-client</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

Exemple d'utilisation Java :

```java
FlotteGrpcClientConfig config = FlotteGrpcClientConfig.of("localhost", 9090, Duration.ofSeconds(5));
try (ReservationFlotteGrpcClient client = new ReservationFlotteGrpcClient(config)) {
    AvailabilityResult dispo = client.verifierDisponibilite("VH-101", "2026-12-20", "2026-12-23");
    if (dispo.disponible()) {
        BlockResult block = client.bloquerVehicule("VH-101", "2026-12-20", "2026-12-23", "RES-42");
    }
}
```

### Mode persistance PostgreSQL (`DB_URL`, `DB_USER`, `DB_PASSWORD`)
Les couches transport (`FlotteServiceImpl`) et métier (`VehicleReservationService`, `TelemetryService`) s'appuient uniquement sur les interfaces `VehicleRepository`, `ReservationBlockRepository` et `PositionRepository`.
- Lorsque `DB_URL` (ou `-Dflotte.db.url`) est renseigné, `FlotteGrpcServer.createConfigured` démarre `HikariDataSource`, applique les migrations Flyway (`V1__init_flotte.sql`, `V2__add_kilometrage.sql`), active la contrainte d'exclusion PostgreSQL `btree_gist` sur `(vehicule_id, tstzrange(date_debut, date_fin, '[)'))`, et stocke les dernières positions + `kilometrage` dans `vehicle_positions`.
- Lorsque `DB_URL` est absent, le serveur bascule automatiquement sur les implémentations `InMemory*` (aucune base de données requise pour les tests unitaires).

Dans le `docker-compose.yml` racine, `flotte-service` est câblé sur `flotte-db` (`postgres:16-alpine`) avec `DB_URL=jdbc:postgresql://flotte-db:5432/flotte`.
