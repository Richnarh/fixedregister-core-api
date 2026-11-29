package com.fixedregister.notification;

import tools.jackson.databind.JsonNode;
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
 * SMSOnlineGH ({@code sms.provider=smsonlinegh}), set up as the bluekios API uses it: {@code POST <url>/v5/message/sms/send}
 * with {@code {"text", "type": 0, "sender", "destinations": ["233..."]}} and {@code Authorization: key <api key>}.
 * <p>
 * The gateway answers HTTP 200 even when it refuses a message (wrong key, no credit, unknown sender id); the outcome is
 * the response's {@code handshake.label}, {@code HSHK_OK} when it was accepted. Anything else, a non-2xx status or no
 * answer within 10 seconds throws {@link HttpSmsSender.SmsSendException}. Only the label is read from the answer and
 * the message never carries the text, which holds the code.
 */
final class SmsOnlineGhSender implements SmsSender {
    static final String SEND_PATH = "/v5/message/sms/send";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    /** Enough for the handshake; a longer answer is cut, never logged. */
    private static final int MAX_ANSWER = 64 * 1024;

    private final HttpClient http;
    private final URI endpoint;
    private final String apiKey;
    private final String senderId;

    SmsOnlineGhSender(String url, String apiKey, String senderId) {
        if (url == null || url.isBlank()) throw new IllegalStateException("sms.provider=smsonlinegh needs sms.smsonlinegh.url");
        if (apiKey == null || apiKey.isBlank()) throw new IllegalStateException("sms.provider=smsonlinegh needs sms.smsonlinegh.api-key (SMS_KEY)");
        if (senderId == null || senderId.isBlank()) {
            throw new IllegalStateException("sms.provider=smsonlinegh needs sms.smsonlinegh.sender-id (SMS_SENDER_ID)");
        }
        String base = url.trim().replaceAll("/+$", "");
        URI parsed = URI.create(base);
        if (!("https".equals(parsed.getScheme()) || "http".equals(parsed.getScheme())) || parsed.getHost() == null) {
            throw new IllegalStateException("sms.smsonlinegh.url must be an http(s) URL with a host");
        }
        this.endpoint = URI.create(base + SEND_PATH);
        this.apiKey = apiKey.trim();
        this.senderId = senderId.trim();
        this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    }

    URI endpoint() {
        return endpoint;
    }

    @Override
    public void send(String toE164, String text) {
        ObjectNode body = JSON.createObjectNode();
        body.put("text", text);
        body.put("type", 0);
        body.put("sender", senderId);
        body.putArray("destinations").add(destination(toE164));
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json; charset=utf-8")
                .header("Authorization", "key " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
        HttpResponse<byte[]> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new HttpSmsSender.SmsSendException("SMS gateway could not be reached: " + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new HttpSmsSender.SmsSendException("SMS request was interrupted", e);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new HttpSmsSender.SmsSendException("SMS gateway refused the message (HTTP " + response.statusCode() + ")", null);
        }
        String label = handshakeLabel(response.body());
        if (!"HSHK_OK".equals(label)) {
            throw new HttpSmsSender.SmsSendException("SMS gateway refused the message (handshake " + label + ")", null);
        }
    }

    /** SMSOnlineGH takes international numbers without the plus: +233241234567 becomes 233241234567. */
    static String destination(String e164) {
        return e164 != null && e164.startsWith("+") ? e164.substring(1) : e164;
    }

    /** The answer's {@code handshake.label}; MISSING_HANDSHAKE or UNREADABLE_RESPONSE when there is none. */
    static String handshakeLabel(byte[] answer) {
        if (answer == null || answer.length == 0) return "UNREADABLE_RESPONSE";
        try {
            byte[] part = answer.length > MAX_ANSWER ? java.util.Arrays.copyOf(answer, MAX_ANSWER) : answer;
            JsonNode root = JSON.readTree(part);
            JsonNode label = root.path("handshake").path("label");
            if (!label.isString()) return "MISSING_HANDSHAKE";
            // labels are short constants (HSHK_OK, HSHK_ERR_...); anything else is not echoed into logs
            String l = label.asString();
            return l.matches("[A-Z0-9_]{1,40}") ? l : "UNREADABLE_RESPONSE";
        } catch (RuntimeException e) {
            return "UNREADABLE_RESPONSE";
        }
    }
}
