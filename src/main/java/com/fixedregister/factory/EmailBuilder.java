package com.fixedregister.factory;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class EmailBuilder {

    private final EmailService emailService;
    private final EmailPram data = new EmailPram();
    private final Map<String, String> templateVariables = new HashMap<>();

    public EmailBuilder(EmailService emailService) {
        this.emailService = emailService;
    }

    public EmailBuilder to(String... to) {
        data.setTo(to);
        return this;
    }

    public EmailBuilder cc(String... cc) {
        data.setCc(Arrays.asList(cc));
        return this;
    }

    public EmailBuilder bcc(String... bcc) {
        data.setBcc(Arrays.asList(bcc));
        return this;
    }

    public EmailBuilder from(String from) {
        data.setFrom(from);
        return this;
    }

    /** Display name on the From line; defaults to {@code system.company-name}. */
    public EmailBuilder fromName(String fromName) {
        data.setFromName(fromName);
        return this;
    }

    public EmailBuilder replyTo(String replyTo) {
        data.setReplyTo(replyTo);
        return this;
    }

    /** An extra header, e.g. List-Unsubscribe. */
    public EmailBuilder header(String name, String value) {
        if (name != null && value != null) {
            if (data.getHeaders() == null) data.setHeaders(new LinkedHashMap<>());
            data.getHeaders().put(name, value);
        }
        return this;
    }

    public EmailBuilder headers(Map<String, String> headers) {
        if (headers != null) headers.forEach(this::header);
        return this;
    }

    public EmailBuilder subject(String subject) {
        data.setSubject(subject);
        return this;
    }

    public EmailBuilder textContent(String text) {
        data.setTextContent(text);
        return this;
    }

    public EmailBuilder htmlContent(String html) {
        data.setHtmlContent(html);
        return this;
    }

    public EmailBuilder loadTemplate(String templatePath) {
        try {
            ClassPathResource resource = new ClassPathResource(templatePath);
            try (InputStream is = resource.getInputStream()) {
                String template = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                data.setHtmlContent(template);
            }
            return this;
        } catch (IOException e) {
            throw new RuntimeException("Failed to load template: " + templatePath, e);
        }
    }

    public EmailBuilder withVariable(String key, String value) {
        if (key != null && value != null) {
            templateVariables.put(key.toUpperCase(), value);
        }
        return this;
    }

    public EmailBuilder withVariables(Map<String, String> variables) {
        if (variables != null) {
            variables.forEach((k, v) -> {
                if (k != null && v != null) {
                    templateVariables.put(k.toUpperCase(), v);
                }
            });
        }
        return this;
    }

    public EmailBuilder withOTP(String fullName, String otpCode) {
        withVariable("USER_NAME", fullName);
        withVariable("OTP_CODE", otpCode);
        return this;
    }

    public EmailBuilder attachment(String filename, Resource resource) {
        if (data.getAttachments() == null) {
            data.setAttachments(new ArrayList<>());
        }
        data.getAttachments().add(new Attachment(filename, resource));
        return this;
    }

    /** An attachment held in memory, with its MIME type (e.g. a stored PDF). */
    public EmailBuilder attachment(String filename, String contentType, byte[] content) {
        if (data.getAttachments() == null) {
            data.setAttachments(new ArrayList<>());
        }
        data.getAttachments().add(new Attachment(filename, new ByteArrayResource(content), contentType));
        return this;
    }

    public EmailBuilder attachHtmlFile(String filename, String htmlContent) {
        ByteArrayResource resource = new ByteArrayResource(htmlContent.getBytes(StandardCharsets.UTF_8));
        String fileName = filename.endsWith(".html") ? filename : filename + ".html";
        return attachment(fileName, resource);
    }

    public EmailBuilder withInlineImage(String contentId, String imageClasspath) {
        try {
            ClassPathResource img = new ClassPathResource(imageClasspath);
            ByteArrayResource resource = new ByteArrayResource(img.getInputStream().readAllBytes());

            if (data.getInlineImages() == null) {
                data.setInlineImages(new HashMap<>());
            }
            data.getInlineImages().put(contentId, resource);
            return this;
        } catch (IOException e) {
            throw new RuntimeException("Failed to load inline image: " + imageClasspath, e);
        }
    }

    public EmailBuilder withLogo(String logoClasspath) {
        return withInlineImage("logoImage", logoClasspath);
    }

    /** Sends the email and returns its Message-ID. */
    public String send() {
        applyTemplateVariables();
        validate();
        return emailService.send(data);
    }

    public EmailPram build() {
        applyTemplateVariables();
        validate();
        return data;
    }

    private void applyTemplateVariables() {
        if (data.getHtmlContent() == null || templateVariables.isEmpty()) {
            return;
        }

        String html = data.getHtmlContent();
        for (Map.Entry<String, String> entry : templateVariables.entrySet()) {
            String upperKey = entry.getKey();
            String value = entry.getValue();
            String pattern = "\\{\\{%s\\}\\}".formatted(Pattern.quote(upperKey));
            html = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE)
                    .matcher(html)
                    .replaceAll(Matcher.quoteReplacement(value));
        }
        data.setHtmlContent(html);
    }

    private void validate() {
        if (data.getTo() == null || data.getTo().length == 0) {
            throw new IllegalArgumentException("At least one recipient (to) is required");
        }
        if (!StringUtils.hasText(data.getSubject())) {
            throw new IllegalArgumentException("Subject is required");
        }
        if (data.getHtmlContent() == null && data.getTextContent() == null) {
            throw new IllegalArgumentException("At least one content type (text or html) is required");
        }
    }
    /** @param contentType MIME type, or null to guess it from the file name */
    public record Attachment(String filename, Resource resource, String contentType) {
        public Attachment(String filename, Resource resource) {
            this(filename, resource, null);
        }
    }
}
