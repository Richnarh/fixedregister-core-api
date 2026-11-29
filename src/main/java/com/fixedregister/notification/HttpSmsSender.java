package com.fixedregister.notification;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * An SMS gateway reached over HTTP ({@code sms.provider=http}): {@code POST <sms.http.url>} with the JSON
 * {@code {"to": "+233...", "from": "<sender id>", "text": "..."}} and {@code Authorization: Bearer <sms.http.api-key>}.
 * Any 2xx is sent; anything else, or no answer within 10 seconds, throws {@link SmsSendException}.
 * <p>
 * This is the generic shape (a relay, or the tests' WireMock gateway). When the gateway is chosen (Hubtel, mNotify,
 * Arkesel, ...), its own request format goes in a provider of its own next to this one.
 */
final class HttpSmsSender implements SmsSender {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient http;
    private final URI url;
    private final String apiKey;
    private final String senderId;

    HttpSmsSender(String url, String apiKey, String senderId) {
        if (url == null || url.isBlank()) throw new IllegalStateException("sms.provider=http needs sms.http.url (SMS_HTTP_URL)");
        if (apiKey == null || apiKey.isBlank()) throw new IllegalStateException("sms.provider=http needs sms.http.api-key (SMS_HTTP_API_KEY)");
        this.url = URI.create(url.trim());
        if (!("https".equals(this.url.getScheme()) || "http".equals(this.url.getScheme())) || this.url.getHost() == null) {
            throw new IllegalStateException("sms.http.url must be an http(s) URL with a host");
        }
        this.apiKey = apiKey.trim();
        this.senderId = senderId == null ? "" : senderId.trim();
        this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    }

    URI url() {
        return url;
    }

    @Override
    public void send(String toE164, String text) {
        ObjectNode body = JSON.createObjectNode();
        body.put("to", toE164);
        if (!senderId.isEmpty()) body.put("from", senderId);
        body.put("text", text);
        HttpRequest request = HttpRequest.newBuilder(url)
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
        HttpResponse<Void> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.discarding());
        } catch (IOException e) {
            throw new SmsSendException("SMS gateway could not be reached: " + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SmsSendException("SMS request was interrupted", e);
        }
        int status = response.statusCode();
        // the body is not read or logged: a gateway may echo the text, which holds the code
        if (status < 200 || status >= 300) throw new SmsSendException("SMS gateway refused the message (HTTP " + status + ")", null);
    }

    /** The gateway did not take the message. The message never carries the text. */
    static final class SmsSendException extends RuntimeException {
        SmsSendException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
