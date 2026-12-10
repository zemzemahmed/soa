package com.locadrive.simulator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpxRouteReaderTest {

    @Test
    void shouldParseBundledSampleTunisiaRouteGpx() throws Exception {
        try (InputStream in = GpxRouteReaderTest.class.getResourceAsStream("/sample-tunisia-route.gpx")) {
            assertNotNull(in, "sample-tunisia-route.gpx should be on classpath");
            List<GpxRouteReader.GpxPoint> points = GpxRouteReader.readTrackPoints(in);
            assertEquals(12, points.size());
            assertEquals(36.799200, points.getFirst().latitude(), 1e-6);
            assertEquals(10.180200, points.getFirst().longitude(), 1e-6);
            assertEquals(36.800160, points.getLast().latitude(), 1e-6);
            assertEquals(10.182050, points.getLast().longitude(), 1e-6);
        }
    }

    @Test
    void shouldRejectDoctypeAndExternalEntitiesInGpxXml() {
        String xxePayload = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE gpx [
                  <!ENTITY secret SYSTEM "file:///etc/passwd">
                ]>
                <gpx version="1.1">
                  <trk><trkseg><trkpt lat="36.8" lon="10.1"/></trkseg></trk>
                </gpx>
                """;
        ByteArrayInputStream stream = new ByteArrayInputStream(xxePayload.getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> GpxRouteReader.readTrackPoints(stream));
    }

    @Test
    void shouldRejectMissingEmptyOrInvalidGpxFiles(@TempDir Path tempDir) throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> GpxRouteReader.readTrackPoints(tempDir.resolve("missing.gpx")));

        Path emptyTrack = tempDir.resolve("empty.gpx");
        Files.writeString(emptyTrack, "<gpx version=\"1.1\"><trk><trkseg/></trk></gpx>");
        assertThrows(IllegalArgumentException.class, () -> GpxRouteReader.readTrackPoints(emptyTrack));

        Path badCoord = tempDir.resolve("bad-coord.gpx");
        Files.writeString(badCoord, "<gpx version=\"1.1\"><trk><trkseg><trkpt lat=\"120.0\" lon=\"10.1\"/></trkseg></trk></gpx>");
        assertThrows(IllegalArgumentException.class, () -> GpxRouteReader.readTrackPoints(badCoord));

        Path missingAttr = tempDir.resolve("missing-lon.gpx");
        Files.writeString(missingAttr, "<gpx version=\"1.1\"><trk><trkseg><trkpt lat=\"36.8\"/></trkseg></trk></gpx>");
        assertThrows(IllegalArgumentException.class, () -> GpxRouteReader.readTrackPoints(missingAttr));
    }

    @Test
    void shouldResolveGpxConfigFromEnvironmentAndCliArg(@TempDir Path tempDir) throws Exception {
        Path customGpx = tempDir.resolve("route.gpx");
        Files.writeString(customGpx, """
                <?xml version="1.0" encoding="UTF-8"?>
                <gpx version="1.1">
                  <trk><trkseg>
                    <trkpt lat="36.8000" lon="10.1800"/>
                    <trkpt lat="36.8001" lon="10.1802"/>
                    <trkpt lat="36.8002" lon="10.1804"/>
                  </trkseg></trk>
                </gpx>
                """);

        GpsSimulatorApplication.ResolvedOptions fromEnv = GpsSimulatorApplication.resolveOptions(
                new String[0], Map.of("GPS_GPX_FILE", customGpx.toString(), "GPS_COUNT", "99", "GPS_INTERVAL_MS", "500"));
        List<VehicleSimulationConfig> configs = GpsSimulatorApplication.buildConfigs(fromEnv);
        assertEquals(1, configs.size());
        assertTrue(configs.getFirst().hasGpxRoute());
        assertEquals(3, configs.getFirst().measurementCount());

        GpsSimulatorApplication.ResolvedOptions fromArg = GpsSimulatorApplication.resolveOptions(
                new String[]{"--gpx=" + customGpx}, Map.of());
        assertEquals(customGpx.toString(), fromArg.gpxFile());

        GpsSimulatorApplication.ResolvedOptions fallbackSynthetic = GpsSimulatorApplication.resolveOptions(
                new String[]{"--count=7"}, Map.of());
        List<VehicleSimulationConfig> syntheticConfigs = GpsSimulatorApplication.buildConfigs(fallbackSynthetic);
        assertFalse(syntheticConfigs.getFirst().hasGpxRoute());
        assertEquals(7, syntheticConfigs.getFirst().measurementCount());
    }
}
