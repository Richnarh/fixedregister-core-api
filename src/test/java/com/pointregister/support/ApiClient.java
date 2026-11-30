package com.pointregister.support;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** A small JSON client for the API under test. */
public final class ApiClient {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newHttpClient();
    private final String base;
    private final Map<String, String> headers;

    public ApiClient(int port) {
        this("http://localhost:" + port + "/api/v1", Map.of());
    }

    private ApiClient(String base, Map<String, String> headers) {
        this.base = base;
        this.headers = headers;
    }

    /** A client that also sends this header on every request (e.g. X-Forwarded-For, as Nginx sets it). */
    public ApiClient withHeader(String name, String value) {
        Map<String, String> more = new LinkedHashMap<>(headers);
        more.put(name, value);
        return new ApiClient(base, Map.copyOf(more));
    }

    public record Response(int status, JsonNode body, HttpResponse<String> raw) {
        public JsonNode data() {
            return body.path("data");
        }

        public String error() {
            return body.path("error").asString();
        }

        /** The refresh cookie the response set, if any. */
        public Optional<String> refreshCookie() {
            return raw.headers().allValues("set-cookie").stream()
                    .filter(c -> c.startsWith("asset_rt="))
                    .map(c -> c.substring("asset_rt=".length(), c.indexOf(';')))
                    .filter(v -> !v.isEmpty())
                    .findFirst();
        }
    }

    public Response get(String path, String token) {
        return send("GET", path, token, null, null);
    }

    public Response post(String path, String token, Object body) {
        return send("POST", path, token, body, null);
    }

    public Response patch(String path, String token, Object body) {
        return send("PATCH", path, token, body, null);
    }

    public Response put(String path, String token, Object body) {
        return send("PUT", path, token, body, null);
    }

    public Response refresh(String refreshCookie) {
        return send("POST", "/auth/refresh", null, null, refreshCookie);
    }

    public Response send(String method, String path, String token, Object body, String refreshCookie) {
        return send(method, path, token, body, refreshCookie, null);
    }

    /** {@code cookies}: more cookies to send, as a Cookie header value ("name=value; name2=value2"). */
    public Response send(String method, String path, String token, Object body, String refreshCookie, String cookies) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                    .header("Content-Type", "application/json")
                    .header("X-Requested-With", "test")
                    .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
            headers.forEach(b::header);
            if (token != null) b.header("Authorization", "Bearer " + token);
            String cookie = refreshCookie == null ? null : "asset_rt=" + refreshCookie;
            if (cookies != null) cookie = cookie == null ? cookies : cookie + "; " + cookies;
            if (cookie != null) b.header("Cookie", cookie);
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            String text = r.body() == null ? "" : r.body().trim();
            JsonNode json = text.startsWith("{") || text.startsWith("[") ? JSON.readTree(text) : JSON.createObjectNode();
            return new Response(r.statusCode(), json, r);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
