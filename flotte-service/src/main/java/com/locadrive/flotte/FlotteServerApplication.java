package com.locadrive.flotte;

import com.locadrive.flotte.server.FlotteGrpcServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * Main entrypoint for running the standalone {@code flotte-service} gRPC server.
 */
public final class FlotteServerApplication {

    public static final int DEFAULT_PORT = 9090;
    private static final Logger log = LoggerFactory.getLogger(FlotteServerApplication.class);

    private FlotteServerApplication() {
    }

    public static void main(String[] args) throws Exception {
        String bindHost = resolveBindHost(args, System.getenv());
        int port = resolvePort(args, System.getenv());
        FlotteGrpcServer server = FlotteGrpcServer.createConfigured(bindHost, port, System.getenv());

        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Signal d'arret JVM recu : fermeture propre du serveur flotte-service");
            server.stop();
        }, "flotte-shutdown-hook"));
        log.info("flotte-service pret a recevoir des requetes gRPC sur {}:{}", server.getBindHost(), server.getPort());
        server.blockUntilShutdown();
    }

    static int resolvePort(String[] args, Map<String, String> env) {
        if (args != null) {
            for (String arg : args) {
                if (arg.startsWith("--port=")) {
                    return Integer.parseInt(arg.substring("--port=".length()));
                }
            }
            if (args.length > 0 && !args[0].startsWith("--")) {
                return Integer.parseInt(args[0]);
            }
        }
        String sysProp = System.getProperty("flotte.grpc.port");
        if (sysProp != null && !sysProp.isBlank()) {
            return Integer.parseInt(sysProp.trim());
        }
        String compatSysProp = System.getProperty("flotte.port");
        if (compatSysProp != null && !compatSysProp.isBlank()) {
            return Integer.parseInt(compatSysProp.trim());
        }
        String envPort = env.get("FLOTTE_PORT");
        if (envPort != null && !envPort.isBlank()) {
            return Integer.parseInt(envPort.trim());
        }
        String envGrpcPort = env.get("FLOTTE_GRPC_PORT");
        if (envGrpcPort != null && !envGrpcPort.isBlank()) {
            return Integer.parseInt(envGrpcPort.trim());
        }
        return DEFAULT_PORT;
    }

    static String resolveBindHost(String[] args, Map<String, String> env) {
        if (args != null) {
            for (String arg : args) {
                if (arg.startsWith("--bind=")) {
                    return arg.substring("--bind=".length()).trim();
                }
            }
        }
        String sysProp = System.getProperty("flotte.grpc.bind");
        if (sysProp != null && !sysProp.isBlank()) {
            return sysProp.trim();
        }
        String envBind = env.get("FLOTTE_GRPC_BIND");
        if (envBind != null && !envBind.isBlank()) {
            return envBind.trim();
        }
        return FlotteGrpcServer.DEFAULT_BIND_HOST;
    }
}
