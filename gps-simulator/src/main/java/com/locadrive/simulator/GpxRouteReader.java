package com.locadrive.simulator;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reads {@code <trkpt lat="..." lon="...">} waypoints from a GPX file using a hardened JDK XML parser
 * (DOCTYPE declarations and external entities disabled).
 */
public final class GpxRouteReader {

    public record GpxPoint(double latitude, double longitude) {
        public GpxPoint {
            if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
                throw new IllegalArgumentException("Invalid GPX latitude: " + latitude);
            }
            if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
                throw new IllegalArgumentException("Invalid GPX longitude: " + longitude);
            }
        }
    }

    private GpxRouteReader() {
    }

    public static List<GpxPoint> readTrackPoints(Path gpxFile) throws IOException {
        Objects.requireNonNull(gpxFile, "gpxFile must not be null");
        if (!Files.isRegularFile(gpxFile)) {
            throw new IllegalArgumentException("GPX file does not exist: " + gpxFile);
        }
        try (InputStream in = Files.newInputStream(gpxFile)) {
            return readTrackPoints(in);
        }
    }

    public static List<GpxPoint> readTrackPoints(InputStream inputStream) throws IOException {
        Objects.requireNonNull(inputStream, "inputStream must not be null");
        Document document = parseSecureXml(inputStream);
        NodeList nodes = document.getElementsByTagNameNS("*", "trkpt");
        if (nodes.getLength() == 0) {
            nodes = document.getElementsByTagName("trkpt");
        }
        if (nodes.getLength() == 0) {
            throw new IllegalArgumentException("GPX file contains no <trkpt> elements");
        }

        List<GpxPoint> points = new ArrayList<>(nodes.getLength());
        for (int i = 0; i < nodes.getLength(); i++) {
            Element element = (Element) nodes.item(i);
            String latRaw = element.getAttribute("lat");
            String lonRaw = element.getAttribute("lon");
            if (latRaw == null || latRaw.isBlank() || lonRaw == null || lonRaw.isBlank()) {
                throw new IllegalArgumentException("GPX <trkpt> #" + (i + 1) + " is missing lat/lon attribute");
            }
            double lat;
            double lon;
            try {
                lat = Double.parseDouble(latRaw.trim());
                lon = Double.parseDouble(lonRaw.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Invalid coordinate number in GPX <trkpt> #" + (i + 1), e);
            }
            points.add(new GpxPoint(lat, lon));
        }
        return List.copyOf(points);
    }

    private static Document parseSecureXml(InputStream inputStream) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setNamespaceAware(true);

            DocumentBuilder builder = factory.newDocumentBuilder();
            return builder.parse(inputStream);
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("Failed to configure secure XML parser", e);
        } catch (SAXException e) {
            throw new IllegalArgumentException("Invalid GPX XML document: " + e.getMessage(), e);
        }
    }
}
