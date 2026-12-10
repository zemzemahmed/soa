package com.locadrive.flotte;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Lightweight TCP probe used by the Docker container HEALTHCHECK for {@code flotte-service}.
 */
public final class FlotteHealthCheck {

    private FlotteHealthCheck() {
    }

    public static void main(String[] args) {
        int port = FlotteServerApplication.resolvePort(args, System.getenv());
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 1500);
        } catch (IOException ex) {
            System.err.println("flotte-service health check failed on port " + port + ": " + ex.getMessage());
            System.exit(1);
        }
    }
}
