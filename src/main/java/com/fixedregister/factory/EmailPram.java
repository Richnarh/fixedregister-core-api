package com.fixedregister.factory;

import org.springframework.core.io.Resource;

import java.util.List;
import java.util.Map;

public class EmailPram {
    private String[] to;
    private List<String> cc;
    private List<String> bcc;
    private String from;
    private String fromName;
    private String replyTo;
    private Map<String, String> headers;
    private String subject;
    private String textContent;
    private String htmlContent;
    private List<EmailBuilder.Attachment> attachments;
    private Map<String, Resource> inlineImages;

    public String[] getTo() { return to; }
    public void setTo(String[] to) { this.to = to; }
    public List<String> getCc() { return cc; }
    public void setCc(List<String> cc) { this.cc = cc; }
    public List<String> getBcc() { return bcc; }
    public void setBcc(List<String> bcc) { this.bcc = bcc; }
    public String getFrom() { return from; }
    public void setFrom(String from) { this.from = from; }
    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }
    public String getReplyTo() { return replyTo; }
    public void setReplyTo(String replyTo) { this.replyTo = replyTo; }
    public Map<String, String> getHeaders() { return headers; }
    public void setHeaders(Map<String, String> headers) { this.headers = headers; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public String getTextContent() { return textContent; }
    public void setTextContent(String textContent) { this.textContent = textContent; }
    public String getHtmlContent() { return htmlContent; }
    public void setHtmlContent(String htmlContent) { this.htmlContent = htmlContent; }
    public List<EmailBuilder.Attachment> getAttachments() { return attachments; }
    public void setAttachments(List<EmailBuilder.Attachment> attachments) { this.attachments = attachments; }
    public Map<String, Resource> getInlineImages() { return inlineImages; }
    public void setInlineImages(Map<String, Resource> inlineImages) { this.inlineImages = inlineImages; }
}
