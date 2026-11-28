package com.fixedregister.factory;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.UnsupportedEncodingException;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

/**
 * The application's one way to send email. {@code fixedregister.mail.provider} ({@code MAIL_PROVIDER}) picks how:
 * <ul>
 *   <li>{@code smtp} (default): Spring's {@link JavaMailSender}, configured with {@code spring.mail.*} (Mailpit locally);</li>
 *   <li>{@code resend}: Resend's HTTP API ({@code RESEND_API_KEY});</li>
 *   <li>{@code postmark}: Postmark's HTTP API ({@code POSTMARK_SERVER_TOKEN}).</li>
 * </ul>
 * With an API provider, {@link #send} returns the provider's message id, which its delivery webhooks quote
 * (docs/EMAIL-SETUP.md). Build messages with {@link #builder()}.
 */
@Service
public class EmailService {
    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    @Value("${system.no-reply.email}")
    private String noReplyEmail;

    @Value("${system.company-name}")
    private String company;

    /** Reply-To when the message sets none ({@code MAIL_REPLY_TO}); blank for none. */
    @Value("${fixedregister.mail.reply-to:}")
    private String defaultReplyTo;

    private final JavaMailSender mailSender;
    /** Null for SMTP. */
    private final MailApi api;

    public EmailService(JavaMailSender mailSender) {
        this(mailSender, (MailApi) null);
    }

    public EmailService(JavaMailSender mailSender, MailApi api) {
        this.mailSender = mailSender;
        this.api = api;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public EmailService(JavaMailSender mailSender,
                        @Value("${fixedregister.mail.provider:smtp}") String provider,
                        @Value("${fixedregister.mail.resend.api-key:}") String resendKey,
                        @Value("${fixedregister.mail.postmark.server-token:}") String postmarkToken,
                        @Value("${fixedregister.mail.postmark.stream:outbound}") String postmarkStream,
                        @Value("${fixedregister.mail.postmark.broadcast-stream:broadcast}") String postmarkBroadcast) {
        this(mailSender, api(provider, resendKey, postmarkToken, postmarkStream, postmarkBroadcast));
    }

    static MailApi api(String provider, String resendKey, String postmarkToken, String stream, String broadcast) {
        String p = provider == null ? "smtp" : provider.trim().toLowerCase(java.util.Locale.ROOT);
        java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(10)).build();
        MailApi api = switch (p) {
            case "", "smtp" -> null;
            case "resend" -> new MailApi.Resend(http, resendKey);
            case "postmark" -> new MailApi.Postmark(http, postmarkToken, stream, broadcast);
            default -> throw new IllegalStateException("Unknown MAIL_PROVIDER '" + provider + "': use smtp, resend or postmark");
        };
        log.info("Outgoing email goes through {}", api == null ? "SMTP (spring.mail.*)" : api.name());
        return api;
    }

    /** The provider mail is sent through now: smtp, resend or postmark. */
    public String providerName() {
        return api == null ? "smtp" : api.name();
    }

    public EmailBuilder builder() {
        return new EmailBuilder(this);
    }

    /**
     * Sends the email and returns its Message-ID.
     *
     * @throws EmailSendException when the server did not accept it; {@link EmailSendException#retryable} says
     *                            whether to try again
     */
    public String send(EmailPram data) {
        data.setReplyTo(replyTo(data));
        if (api != null) {
            String fromAddress = data.getFrom() != null ? data.getFrom() : noReplyEmail;
            String fromName = data.getFromName() != null ? data.getFromName() : company;
            try {
                return api.send(data, fromAddress, fromName);
            } catch (EmailSendException e) {
                log.warn("Email to {} failed ({}): {}", Arrays.toString(data.getTo()), e.retryable ? "retryable" : "permanent", e.getMessage());
                throw e;
            }
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setTo(data.getTo());
            if (data.getCc() != null && !data.getCc().isEmpty()) {
                helper.setCc(data.getCc().toArray(new String[0]));
            }
            if (data.getBcc() != null && !data.getBcc().isEmpty()) {
                helper.setBcc(data.getBcc().toArray(new String[0]));
            }
            helper.setSubject(data.getSubject());
            String fromAddress = data.getFrom() != null ? data.getFrom() : noReplyEmail;
            String fromName = data.getFromName() != null ? data.getFromName() : company;
            helper.setFrom(new InternetAddress(fromAddress, fromName, "UTF-8"));
            if (data.getReplyTo() != null) {
                helper.setReplyTo(data.getReplyTo());
            }

            if (data.getHtmlContent() != null) {
                helper.setText(data.getTextContent() != null ? data.getTextContent() : "", data.getHtmlContent());
            } else if (data.getTextContent() != null) {
                helper.setText(data.getTextContent());
            }

            if (data.getInlineImages() != null) {
                for (var image : data.getInlineImages().entrySet()) {
                    helper.addInline(image.getKey(), image.getValue());
                }
            }

            if (data.getAttachments() != null) {
                for (EmailBuilder.Attachment att : data.getAttachments()) {
                    if (att.contentType() != null) {
                        helper.addAttachment(att.filename(), att.resource(), att.contentType());
                    } else {
                        helper.addAttachment(att.filename(), att.resource());
                    }
                }
            }

            if (data.getHeaders() != null) {
                for (Map.Entry<String, String> h : data.getHeaders().entrySet()) {
                    message.addHeader(h.getKey(), h.getValue());
                }
            }

            int at = fromAddress.indexOf('@');
            String domain = at >= 0 ? fromAddress.substring(at + 1) : "fixedregister.local";
            String messageId = "<" + UUID.randomUUID() + "@" + domain + ">";
            message.saveChanges();
            message.setHeader("Message-ID", messageId);

            mailSender.send(message);
            return messageId;
        } catch (MailParseException | MailPreparationException e) {
            throw failure(data, e, false);
        } catch (MailException e) {
            throw failure(data, e, true);
        } catch (MessagingException | UnsupportedEncodingException e) {
            throw failure(data, e, false);
        }
    }

    /**
     * The message's own Reply-To, else {@code fixedregister.mail.reply-to}. An invalid address is skipped with a warning
     * (the default is tried next) so the mail still goes; null when neither is usable.
     */
    String replyTo(EmailPram data) {
        String own = data.getReplyTo();
        if (own != null && !own.isBlank()) {
            if (validAddress(own)) return own.trim();
            log.warn("Email \"{}\": Reply-To '{}' is not a valid address; using the default", forLog(data.getSubject()), forLog(own));
        }
        if (defaultReplyTo == null || defaultReplyTo.isBlank()) return null;
        if (validAddress(defaultReplyTo)) return defaultReplyTo.trim();
        log.warn("fixedregister.mail.reply-to (MAIL_REPLY_TO) '{}' is not a valid address; sending without Reply-To", forLog(defaultReplyTo));
        return null;
    }

    /** A value safe for one log line: control characters (CR/LF could forge entries) shown as '?', capped at 200. */
    private static String forLog(String s) {
        if (s == null) return null;
        String clean = s.replaceAll("\\p{Cntrl}", "?");
        return clean.length() > 200 ? clean.substring(0, 200) + "…" : clean;
    }

    /** One plain address (no display name, no list), strictly parsed. */
    static boolean validAddress(String s) {
        String a = s.trim();
        if (a.isEmpty() || a.indexOf('@') <= 0 || a.indexOf('@') == a.length() - 1) return false;
        try {
            InternetAddress parsed = new InternetAddress(a, true);
            parsed.validate();
            return a.equals(parsed.getAddress());
        } catch (jakarta.mail.internet.AddressException e) {
            return false;
        }
    }

    private static EmailSendException failure(EmailPram data, Exception e, boolean retryable) {
        log.warn("Email to {} failed ({}): {}", Arrays.toString(data.getTo()), retryable ? "retryable" : "permanent", e.getMessage());
        return new EmailSendException("Failed to send email: " + e.getMessage(), retryable, e);
    }
}
