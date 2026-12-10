# LocaDrive – Architecture gRPC

Implémentation Java 25 / Maven complète et autonome de l'architecture gRPC du projet **LocaDrive** (`flotte-service`, `gps-simulator`, `reservation-grpc-client`).

Ce dépôt couvre exclusivement la couche gRPC :
- Serveur gRPC central dans `flotte-service` (4 RPCs : Unary, Client Streaming, Server Streaming).
- Contrat Protocol Buffers (`flotte-service/src/main/proto/flotte.proto`).
- Client gRPC réutilisable `reservation-grpc-client` prêt à être intégré dans `reservation-service`.
- Simulateur GPS logiciel `gps-simulator` (sans matériel physique).
- Dépôts en mémoire thread-safe conçus par interfaces pour permettre une migration ultérieure vers PostgreSQL sans modifier ni le `.proto` ni la logique métier.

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
   - `BloquerVehicule(BloquerVehiculeRequest) -> BloquerVehiculeResponse`
2. **Client Streaming RPC** :
   - `EnvoyerTelemetrie(stream TelemetrieRequest) -> TelemetrieResponse`
3. **Server Streaming RPC** :
   - `SuivrePosition(SuivrePositionRequest) -> stream PositionResponse`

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
│       │   │   ├── repository/                    # Interfaces & implémentations InMemory*
│       │   │   ├── server/FlotteGrpcServer.java   # Cycle de vie serveur Netty gRPC
│       │   │   └── service/                       # VehicleReservationService, TelemetryService, TelemetryHub, DateTimeParser
│       │   └── resources/logback.xml
│       └── test/java/com/locadrive/flotte/        # Tests unitaires, gRPC InProcess & intégration TCP
├── gps-simulator/
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/locadrive/simulator/     # GpsSimulator, GpsSimulatorApplication, configs
│       └── test/java/com/locadrive/simulator/     # Tests JUnit 5 du simulateur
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

Exécuter toute la suite de tests JUnit 5 gRPC (48 tests : 35 dans `flotte-service`, 4 dans `gps-simulator`, 9 dans `reservation-grpc-client`) :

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
- `--host=localhost` / `--port=9090`
- `--vehicles=VH-101,VH-102` (simulation simultanée de plusieurs véhicules)
- `--count=15` (nombre de mesures)
- `--interval=1000` (intervalle en ms)
- `--lat=35.6781` / `--lon=10.0963` / `--speed=52.0`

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

### Migrer la persistance vers PostgreSQL
Les couches transport (`FlotteServiceImpl`) et métier (`VehicleReservationService`, `TelemetryService`) dépendent uniquement des interfaces :
- `com.locadrive.flotte.repository.VehicleRepository`
- `com.locadrive.flotte.repository.ReservationBlockRepository`
- `com.locadrive.flotte.repository.PositionRepository`

Il suffit d'injecter des implémentations JDBC/JPA PostgreSQL dans `FlotteGrpcServer` sans modifier `flotte.proto` ni les services métier.
