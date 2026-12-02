package com.pointregister.geo.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** The pure rules of the map: positions, GeoJSON points and polygons, their box, centre and area, and viewports. */
public final class GeoRules {
    static final JsonMapper JSON = JsonMapper.builder().build();
    /** The earth's mean radius, in metres. */
    static final double R = 6_371_008.8;
    static final int MAX_POINTS = 2000;

    private GeoRules() {
    }

    /** A point: its latitude and longitude, 6 decimals (about 10 cm). */
    public record Point(BigDecimal lat, BigDecimal lng) {
    }

    /** A viewport: the south-west and north-east corners. */
    public record Box(BigDecimal minLat, BigDecimal minLng, BigDecimal maxLat, BigDecimal maxLng) {
        boolean contains(BigDecimal lat, BigDecimal lng) {
            return lat.compareTo(minLat) >= 0 && lat.compareTo(maxLat) <= 0 && lng.compareTo(minLng) >= 0 && lng.compareTo(maxLng) <= 0;
        }
    }

    /** A checked geometry: its GeoJSON (rings closed), box, centre and area (polygons). */
    public record Shape(String geoJson, String type, Box box, Point centre, BigDecimal areaM2) {
    }

    /** 400 {@code POSITION_INVALID} unless a latitude in [-90, 90] and a longitude in [-180, 180] are both given. */
    static Point point(BigDecimal lat, BigDecimal lng) {
        if (lat == null || lng == null || Math.abs(lat.doubleValue()) > 90 || Math.abs(lng.doubleValue()) > 180) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Give a latitude (-90 to 90) and a longitude (-180 to 180).", "POSITION_INVALID");
        }
        return new Point(lat.setScale(6, RoundingMode.HALF_UP), lng.setScale(6, RoundingMode.HALF_UP));
    }

    /** An accuracy in metres: 0 or more (400 {@code POSITION_INVALID}); null when not known. */
    static BigDecimal accuracy(BigDecimal metres) {
        if (metres == null) return null;
        if (metres.signum() < 0 || metres.compareTo(new BigDecimal("9999999")) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The accuracy is a distance in metres.", "POSITION_INVALID");
        }
        return metres.setScale(1, RoundingMode.HALF_UP);
    }

    /**
     * A viewport {@code minLng,minLat,maxLng,maxLat} (the GeoJSON bbox order); null when not given. 400
     * {@code BBOX_INVALID}.
     */
    static Box box(String bbox) {
        if (bbox == null || bbox.isBlank()) return null;
        String[] p = bbox.split(",");
        if (p.length != 4) throw badBox();
        try {
            Point sw = point(new BigDecimal(p[1].strip()), new BigDecimal(p[0].strip()));
            Point ne = point(new BigDecimal(p[3].strip()), new BigDecimal(p[2].strip()));
            if (sw.lat().compareTo(ne.lat()) > 0 || sw.lng().compareTo(ne.lng()) > 0) throw badBox();
            return new Box(sw.lat(), sw.lng(), ne.lat(), ne.lng());
        } catch (NumberFormatException | ApiError e) {
            throw badBox();
        }
    }

    private static ApiError badBox() {
        return new ApiError(HttpStatus.BAD_REQUEST, "Give the view as minLng,minLat,maxLng,maxLat.", "BBOX_INVALID");
    }

    /**
     * A GeoJSON Point or Polygon (outer ring and holes) checked: positions in range, rings of at least 4 positions
     * (closed when they are not), at most {@link #MAX_POINTS} positions in all. 400 {@code GEOMETRY_INVALID}.
     */
    static Shape shape(JsonNode geometry) {
        if (geometry == null || !geometry.isObject()) throw badShape("Give a GeoJSON Point or Polygon.");
        String type = geometry.path("type").asString("");
        JsonNode coords = geometry.get("coordinates");
        if ("Point".equals(type)) {
            Point p = position(coords);
            ObjectNode g = JSON.createObjectNode().put("type", "Point");
            g.putArray("coordinates").add(p.lng()).add(p.lat());
            return new Shape(g.toString(), type, new Box(p.lat(), p.lng(), p.lat(), p.lng()), p, null);
        }
        if (!"Polygon".equals(type)) throw badShape("Give a GeoJSON Point or Polygon.");
        if (coords == null || !coords.isArray() || coords.isEmpty()) throw badShape("A polygon needs its outer ring.");
        List<List<Point>> rings = new ArrayList<>();
        int count = 0;
        for (JsonNode ring : coords) {
            if (!ring.isArray()) throw badShape("Each ring is a list of [lng, lat] positions.");
            List<Point> r = new ArrayList<>();
            for (JsonNode pos : ring) r.add(position(pos));
            if (!r.isEmpty() && !r.getFirst().equals(r.getLast())) r.add(r.getFirst());
            if (r.size() < 4) throw badShape("A ring needs at least 3 distinct corners.");
            count += r.size();
            if (count > MAX_POINTS) throw badShape("At most " + MAX_POINTS + " positions.");
            rings.add(r);
        }
        ObjectNode g = JSON.createObjectNode().put("type", "Polygon");
        ArrayNode out = g.putArray("coordinates");
        for (List<Point> r : rings) {
            ArrayNode a = out.addArray();
            for (Point p : r) a.addArray().add(p.lng()).add(p.lat());
        }
        List<Point> outer = rings.getFirst();
        BigDecimal minLat = outer.getFirst().lat(), maxLat = minLat, minLng = outer.getFirst().lng(), maxLng = minLng;
        for (Point p : outer) {
            minLat = minLat.min(p.lat());
            maxLat = maxLat.max(p.lat());
            minLng = minLng.min(p.lng());
            maxLng = maxLng.max(p.lng());
        }
        double area = Math.abs(signedArea(outer));
        for (int i = 1; i < rings.size(); i++) area -= Math.abs(signedArea(rings.get(i)));
        if (area <= 0) throw badShape("The polygon has no area.");
        if (area > 1e13) throw badShape("The polygon is too large (more than 10 million square kilometres).");
        return new Shape(g.toString(), type, new Box(minLat, minLng, maxLat, maxLng), centroid(outer),
                BigDecimal.valueOf(area).setScale(2, RoundingMode.HALF_UP));
    }

    private static Point position(JsonNode pos) {
        if (pos == null || !pos.isArray() || pos.size() < 2 || !pos.get(0).isNumber() || !pos.get(1).isNumber()) {
            throw badShape("A position is [lng, lat].");
        }
        try {
            return point(pos.get(1).decimalValue(), pos.get(0).decimalValue());
        } catch (ApiError | NumberFormatException | ArithmeticException e) {
            throw badShape("A position is [lng, lat], within range.");
        }
    }

    /** The ring's area in square metres on a local flat projection (signed: positive anticlockwise). */
    static double signedArea(List<Point> ring) {
        double lat0 = Math.toRadians(ring.stream().mapToDouble(p -> p.lat().doubleValue()).average().orElse(0));
        double sum = 0;
        for (int i = 0; i + 1 < ring.size(); i++) {
            double[] a = project(ring.get(i), lat0);
            double[] b = project(ring.get(i + 1), lat0);
            sum += a[0] * b[1] - b[0] * a[1];
        }
        return sum / 2;
    }

    /** The ring's centre of area (its corners' average when it has none). */
    static Point centroid(List<Point> ring) {
        double lat0 = Math.toRadians(ring.stream().mapToDouble(p -> p.lat().doubleValue()).average().orElse(0));
        double a = 0, cx = 0, cy = 0;
        for (int i = 0; i + 1 < ring.size(); i++) {
            double[] p = project(ring.get(i), lat0);
            double[] q = project(ring.get(i + 1), lat0);
            double cross = p[0] * q[1] - q[0] * p[1];
            a += cross;
            cx += (p[0] + q[0]) * cross;
            cy += (p[1] + q[1]) * cross;
        }
        if (Math.abs(a) < 1e-9) {
            double lat = ring.stream().mapToDouble(p -> p.lat().doubleValue()).average().orElse(0);
            double lng = ring.stream().mapToDouble(p -> p.lng().doubleValue()).average().orElse(0);
            return point(BigDecimal.valueOf(lat), BigDecimal.valueOf(lng));
        }
        a /= 2;
        double x = cx / (6 * a);
        double y = cy / (6 * a);
        return point(BigDecimal.valueOf(Math.toDegrees(y / R)), BigDecimal.valueOf(Math.toDegrees(x / (R * Math.cos(lat0)))));
    }

    private static double[] project(Point p, double lat0) {
        return new double[]{R * Math.toRadians(p.lng().doubleValue()) * Math.cos(lat0), R * Math.toRadians(p.lat().doubleValue())};
    }

    private static ApiError badShape(String message) {
        return new ApiError(HttpStatus.BAD_REQUEST, message, "GEOMETRY_INVALID");
    }
}
