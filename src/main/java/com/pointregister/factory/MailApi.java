package com.pointregister.factory;

import org.springframework.core.io.Resource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * An email provider's HTTP API: the alternative to SMTP that {@link EmailService} uses when {@code MAIL_PROVIDER} is
 * {@code resend} or {@code postmark}. Sending over the API returns the provider's own message id, which is what
 * its delivery webhooks quote, so Sent → Delivered → Opened and bounces can be matched to the outbox row.
 * <p>
 * Failures follow {@link EmailSendException}: 429 and 5xx (and network errors) are retryable, other 4xx are not.
 */
public abstract class MailApi {
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final HttpClient http;
    protected final URI endpoint;

    protected MailApi(HttpClient http, String endpoint) {
        this.http = http;
        this.endpoint = URI.create(endpoint);
    }

    /** The provider name for mail sent this way. */
    public abstract String name();

    /** The request body for this message (tests read it). */
    abstract ObjectNode body(EmailPram p, String fromAddress, String fromName);

    abstract HttpRequest.Builder authorise(HttpRequest.Builder b);

    /** The provider's message id from a 2xx response body. */
    abstract String messageId(JsonNode response);

    /** Sends the message; returns the provider's message id. */
    public String send(EmailPram p, String fromAddress, String fromName) {
        String json = JSON.writeValueAsString(body(p, fromAddress, fromName));
        HttpRequest req = authorise(HttpRequest.newBuilder(endpoint)
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))).build();
        HttpResponse<String> res;
        try {
            res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new EmailSendException(name() + " could not be reached: " + e.getMessage(), true, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EmailSendException(name() + " request was interrupted", true, e);
        }
        int status = res.statusCode();
        if (status >= 200 && status < 300) {
            String id = messageId(JSON.readTree(res.body() == null || res.body().isBlank() ? "{}" : res.body()));
            if (id == null || id.isBlank()) throw new EmailSendException(name() + " accepted the message but returned no id", false);
            return id;
        }
        boolean retryable = status == 429 || status >= 500;
        throw new EmailSendException(name() + " refused the message (HTTP " + status + "): " + abbreviate(res.body()), retryable);
    }

    static String abbreviate(String s) {
        if (s == null) return "";
        return s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }

    static String base64(Resource r) {
        try {
            return Base64.getEncoder().encodeToString(r.getContentAsByteArray());
        } catch (IOException e) {
            throw new EmailSendException("Attachment could not be read: " + e.getMessage(), false, e);
        }
    }

    static String formatted(String address, String name) {
        if (name == null || name.isBlank()) return address;
        String n = name.replace("\\", "").replace("\"", "'");
        return "\"" + n + "\" <" + address + ">";
    }

    static void addAll(ArrayNode a, List<String> values) {
        if (values != null) values.forEach(a::add);
    }

    static String guessType(String filename) {
        String f = filename == null ? "" : filename.toLowerCase();
        if (f.endsWith(".pdf")) return "application/pdf";
        if (f.endsWith(".png")) return "image/png";
        if (f.endsWith(".jpg") || f.endsWith(".jpeg")) return "image/jpeg";
        if (f.endsWith(".ics")) return "text/calendar";
        if (f.endsWith(".html")) return "text/html";
        return "application/octet-stream";
    }

    // ================================================================================================= Resend

    /** <a href="https://resend.com/docs/api-reference/emails/send-email">Resend</a>: {@code POST /emails}, bearer key. */
    public static final class Resend extends MailApi {
        private final String apiKey;

        public Resend(HttpClient http, String apiKey) {
            this(http, apiKey, "https://api.resend.com/emails");
        }

        Resend(HttpClient http, String apiKey, String endpoint) {
            super(http, endpoint);
            if (apiKey == null || apiKey.isBlank()) throw new IllegalStateException("MAIL_PROVIDER=resend needs RESEND_API_KEY");
            this.apiKey = apiKey.trim();
        }

        @Override public String name() { return "resend"; }

        @Override
        ObjectNode body(EmailPram p, String fromAddress, String fromName) {
            ObjectNode b = JSON.createObjectNode();
            b.put("from", formatted(fromAddress, fromName));
            addAll(b.putArray("to"), List.of(p.getTo()));
            if (p.getCc() != null && !p.getCc().isEmpty()) addAll(b.putArray("cc"), p.getCc());
            if (p.getBcc() != null && !p.getBcc().isEmpty()) addAll(b.putArray("bcc"), p.getBcc());
            if (p.getReplyTo() != null) b.put("reply_to", p.getReplyTo());
            b.put("subject", p.getSubject());
            if (p.getHtmlContent() != null) b.put("html", p.getHtmlContent());
            if (p.getTextContent() != null) b.put("text", p.getTextContent());
            if (p.getHeaders() != null && !p.getHeaders().isEmpty()) {
                ObjectNode h = b.putObject("headers");
                p.getHeaders().forEach(h::put);
            }
            ArrayNode files = JSON.createArrayNode();
            if (p.getAttachments() != null) {
                for (EmailBuilder.Attachment a : p.getAttachments()) {
                    ObjectNode f = files.addObject();
                    f.put("filename", a.filename());
                    f.put("content", base64(a.resource()));
                    f.put("content_type", a.contentType() != null ? a.contentType() : guessType(a.filename()));
                }
            }
            if (p.getInlineImages() != null) {
                for (Map.Entry<String, Resource> img : p.getInlineImages().entrySet()) {
                    ObjectNode f = files.addObject();
                    f.put("filename", img.getKey() + ".png");
                    f.put("content", base64(img.getValue()));
                    f.put("content_id", img.getKey());
                }
            }
            if (!files.isEmpty()) b.set("attachments", files);
            return b;
        }

        @Override
        HttpRequest.Builder authorise(HttpRequest.Builder b) {
            return b.header("Authorization", "Bearer " + apiKey);
        }

        @Override
        String messageId(JsonNode r) {
            return r.path("id").asString(null);
        }
    }

    // =============================================================================================== Postmark

    /** <a href="https://postmarkapp.com/developer/user-guide/send-email-with-api">Postmark</a>: {@code POST /email}, server token. */
    public static final class Postmark extends MailApi {
        private final String serverToken;
        private final String stream;
        private final String broadcastStream;

        /**
         * @param stream          message stream for transactional mail (Postmark's default is "outbound")
         * @param broadcastStream stream for marketing mail (it carries List-Unsubscribe); Postmark keeps the two apart
         */
        public Postmark(HttpClient http, String serverToken, String stream, String broadcastStream) {
            this(http, serverToken, stream, broadcastStream, "https://api.postmarkapp.com/email");
        }

        Postmark(HttpClient http, String serverToken, String stream, String broadcastStream, String endpoint) {
            super(http, endpoint);
            if (serverToken == null || serverToken.isBlank()) throw new IllegalStateException("MAIL_PROVIDER=postmark needs POSTMARK_SERVER_TOKEN");
            this.serverToken = serverToken.trim();
            this.stream = stream == null || stream.isBlank() ? "outbound" : stream.trim();
            this.broadcastStream = broadcastStream == null || broadcastStream.isBlank() ? "broadcast" : broadcastStream.trim();
        }

        @Override public String name() { return "postmark"; }

        @Override
        ObjectNode body(EmailPram p, String fromAddress, String fromName) {
            ObjectNode b = JSON.createObjectNode();
            b.put("From", formatted(fromAddress, fromName));
            b.put("To", String.join(",", p.getTo()));
            if (p.getCc() != null && !p.getCc().isEmpty()) b.put("Cc", String.join(",", p.getCc()));
            if (p.getBcc() != null && !p.getBcc().isEmpty()) b.put("Bcc", String.join(",", p.getBcc()));
            if (p.getReplyTo() != null) b.put("ReplyTo", p.getReplyTo());
            b.put("Subject", p.getSubject());
            if (p.getHtmlContent() != null) b.put("HtmlBody", p.getHtmlContent());
            if (p.getTextContent() != null) b.put("TextBody", p.getTextContent());
            boolean marketing = p.getHeaders() != null && p.getHeaders().containsKey("List-Unsubscribe");
            b.put("MessageStream", marketing ? broadcastStream : stream);
            b.put("TrackOpens", true);
            if (p.getHeaders() != null && !p.getHeaders().isEmpty()) {
                ArrayNode h = b.putArray("Headers");
                p.getHeaders().forEach((k, v) -> h.addObject().put("Name", k).put("Value", v));
            }
            ArrayNode files = JSON.createArrayNode();
            if (p.getAttachments() != null) {
                for (EmailBuilder.Attachment a : p.getAttachments()) {
                    files.addObject().put("Name", a.filename()).put("Content", base64(a.resource()))
                            .put("ContentType", a.contentType() != null ? a.contentType() : guessType(a.filename()));
                }
            }
            if (p.getInlineImages() != null) {
                for (Map.Entry<String, Resource> img : p.getInlineImages().entrySet()) {
                    files.addObject().put("Name", img.getKey() + ".png").put("Content", base64(img.getValue()))
                            .put("ContentType", "image/png").put("ContentID", "cid:" + img.getKey());
                }
            }
            if (!files.isEmpty()) b.set("Attachments", files);
            return b;
        }

        @Override
        HttpRequest.Builder authorise(HttpRequest.Builder b) {
            return b.header("X-Postmark-Server-Token", serverToken);
        }

        @Override
        String messageId(JsonNode r) {
            if (r.path("ErrorCode").asInt(0) != 0) {
                throw new EmailSendException("postmark refused the message: " + r.path("Message").asString(""), false);
            }
            return r.path("MessageID").asString(null);
        }
    }
}
