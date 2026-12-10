package com.locadrive.flotte.server;

import com.locadrive.flotte.grpc.FlotteServiceImpl;
import com.locadrive.flotte.repository.FlotteDataSourceFactory;
import com.locadrive.flotte.repository.InMemoryPositionRepository;
import com.locadrive.flotte.repository.InMemoryReservationBlockRepository;
import com.locadrive.flotte.repository.InMemoryVehicleRepository;
import com.locadrive.flotte.repository.JdbcPositionRepository;
import com.locadrive.flotte.repository.JdbcReservationBlockRepository;
import com.locadrive.flotte.repository.JdbcVehicleRepository;
import com.locadrive.flotte.repository.PositionRepository;
import com.locadrive.flotte.repository.ReservationBlockRepository;
import com.locadrive.flotte.repository.VehicleRepository;
import com.locadrive.flotte.service.TelemetryHub;
import com.locadrive.flotte.service.TelemetryService;
import com.locadrive.flotte.service.VehicleReservationService;
import com.zaxxer.hikari.HikariDataSource;
import io.grpc.Server;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Embedded gRPC server lifecycle wrapper for {@code flotte-service}.
 * Binds explicitly to {@code 0.0.0.0} by default so container and host callers can connect.
 */
public class FlotteGrpcServer implements AutoCloseable {

    public static final String DEFAULT_BIND_HOST = "0.0.0.0";

    private static final Logger log = LoggerFactory.getLogger(FlotteGrpcServer.class);

    private final String bindHost;
    private final int configuredPort;
    private final VehicleRepository vehicleRepository;
    private final ReservationBlockRepository reservationBlockRepository;
    private final PositionRepository positionRepository;
    private final TelemetryHub telemetryHub;
    private final VehicleReservationService reservationService;
    private final TelemetryService telemetryService;
    private final Server server;
    private final AutoCloseable managedResource;

    public FlotteGrpcServer(int port) {
        this(DEFAULT_BIND_HOST, port);
    }

    public FlotteGrpcServer(String bindHost, int port) {
        this(
                bindHost,
                port,
                InMemoryVehicleRepository.withDefaultVehicles(),
                new InMemoryReservationBlockRepository(),
                new InMemoryPositionRepository());
    }

    public FlotteGrpcServer(
            int port,
            VehicleRepository vehicleRepository,
            ReservationBlockRepository reservationBlockRepository,
            PositionRepository positionRepository) {
        this(DEFAULT_BIND_HOST, port, vehicleRepository, reservationBlockRepository, positionRepository);
    }

    public FlotteGrpcServer(
            String bindHost,
            int port,
            VehicleRepository vehicleRepository,
            ReservationBlockRepository reservationBlockRepository,
            PositionRepository positionRepository) {
        this(bindHost, port, vehicleRepository, reservationBlockRepository, positionRepository, null);
    }

    public FlotteGrpcServer(
            String bindHost,
            int port,
            VehicleRepository vehicleRepository,
            ReservationBlockRepository reservationBlockRepository,
            PositionRepository positionRepository,
            AutoCloseable managedResource) {
        Objects.requireNonNull(bindHost, "bindHost must not be null");
        if (bindHost.isBlank()) {
            throw new IllegalArgumentException("bindHost must not be blank");
        }
        this.bindHost = bindHost.trim();
        this.configuredPort = port;
        this.vehicleRepository = Objects.requireNonNull(vehicleRepository, "vehicleRepository must not be null");
        this.reservationBlockRepository = Objects.requireNonNull(
                reservationBlockRepository, "reservationBlockRepository must not be null");
        this.positionRepository = Objects.requireNonNull(positionRepository, "positionRepository must not be null");
        this.managedResource = managedResource;

        this.telemetryHub = new TelemetryHub(this.positionRepository);
        this.reservationService = new VehicleReservationService(
                this.vehicleRepository, this.reservationBlockRepository);
        this.telemetryService = new TelemetryService(
                this.vehicleRepository, this.positionRepository, this.telemetryHub);

        FlotteServiceImpl serviceImpl = new FlotteServiceImpl(reservationService, telemetryService);
        this.server = NettyServerBuilder.forAddress(new InetSocketAddress(this.bindHost, port))
                .addService(serviceImpl)
                .build();
    }

    /**
     * Builds a server wired to PostgreSQL when {@code DB_URL} (or {@code -Dflotte.db.url}) is set,
     * falling back to thread-safe in-memory repositories when no database URL is configured.
     */
    public static FlotteGrpcServer createConfigured(String bindHost, int port, Map<String, String> env) {
        String dbUrl = FlotteDataSourceFactory.resolveDbUrl(env);
        if (dbUrl != null) {
            String dbUser = FlotteDataSourceFactory.resolveDbUser(env);
            String dbPassword = FlotteDataSourceFactory.resolveDbPassword(env);
            log.info("Mode persistance PostgreSQL active (DB_URL={}, DB_USER={})", dbUrl, dbUser);
            HikariDataSource dataSource = FlotteDataSourceFactory.createAndMigrate(dbUrl, dbUser, dbPassword);
            return new FlotteGrpcServer(
                    bindHost,
                    port,
                    new JdbcVehicleRepository(dataSource),
                    new JdbcReservationBlockRepository(dataSource),
                    new JdbcPositionRepository(dataSource),
                    dataSource);
        }
        log.info("Mode persistance en memoire active (DB_URL non defini)");
        return new FlotteGrpcServer(
                bindHost,
                port,
                InMemoryVehicleRepository.withDefaultVehicles(),
                new InMemoryReservationBlockRepository(),
                new InMemoryPositionRepository(),
                null);
    }

    public void start() throws IOException {
        server.start();
        log.info("Serveur gRPC flotte-service demarre sur {}:{} (vehicules precharges : {})",
                bindHost, getPort(), vehicleRepository.findAll().size());
    }

    public String getBindHost() {
        return bindHost;
    }

    public int getPort() {
        return server.getPort();
    }

    public void blockUntilShutdown() throws InterruptedException {
        server.awaitTermination();
    }

    public void stop() {
        log.info("Arret du serveur gRPC flotte-service ({}:{})...", bindHost, configuredPort);
        telemetryHub.shutdown();
        server.shutdown();
        try {
            if (!server.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warn("Arret force du serveur gRPC apres expiration du delai");
                server.shutdownNow();
                server.awaitTermination(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            server.shutdownNow();
            Thread.currentThread().interrupt();
        } finally {
            if (managedResource != null) {
                try {
                    managedResource.close();
                } catch (Exception e) {
                    log.warn("Erreur lors de la fermeture de la ressource de persistance : {}", e.getMessage());
                }
            }
        }
        log.info("Serveur gRPC flotte-service arrete");
    }

    @Override
    public void close() {
        stop();
    }

    public VehicleRepository getVehicleRepository() {
        return vehicleRepository;
    }

    public ReservationBlockRepository getReservationBlockRepository() {
        return reservationBlockRepository;
    }

    public PositionRepository getPositionRepository() {
        return positionRepository;
    }

    public TelemetryHub getTelemetryHub() {
        return telemetryHub;
    }

    public VehicleReservationService getReservationService() {
        return reservationService;
    }

    public TelemetryService getTelemetryService() {
        return telemetryService;
    }
}
