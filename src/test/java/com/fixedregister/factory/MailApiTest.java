package com.fixedregister.factory;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.net.http.HttpClient;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Carry-over item 13: the Resend and Postmark clients against a WireMock provider, including its failures. Whether a
 * failure is retryable decides whether the message is tried again: 429, 5xx and network errors are; other 4xx are not.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MailApiTest {
    private final WireMockServer provider = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
    private final HttpClient http = HttpClient.newHttpClient();
    private MailApi resend;
    private MailApi postmark;

    @BeforeAll
    void start() {
        provider.start();
        resend = new MailApi.Resend(http, "re_key", provider.baseUrl() + "/emails");
        postmark = new MailApi.Postmark(http, "pm_token", "outbound", "broadcast", provider.baseUrl() + "/email");
    }

    @AfterAll
    void stop() {
        provider.stop();
    }

    @BeforeEach
    void reset() {
        provider.resetAll();
    }

    @Test
    void resendReturnsItsMessageId() {
        provider.stubFor(post("/emails").willReturn(okJson("{\"id\":\"re_123\"}")));
        assertThat(resend.send(message(), "no-reply@asset.test", "Point Register")).isEqualTo("re_123");
        provider.verify(postRequestedFor(urlEqualTo("/emails"))
                .withHeader("Authorization", equalTo("Bearer re_key"))
                .withRequestBody(matchingJsonPath("$.to[0]", equalTo("ama@example.test")))
                .withRequestBody(matchingJsonPath("$.from", equalTo("\"Point Register\" <no-reply@asset.test>")))
                .withRequestBody(matchingJsonPath("$.text", equalTo("Your code is 123456."))));
    }

    @Test
    void postmarkReturnsItsMessageId() {
        provider.stubFor(post("/email").willReturn(okJson("{\"ErrorCode\":0,\"MessageID\":\"pm-1\"}")));
        assertThat(postmark.send(message(), "no-reply@asset.test", "Point Register")).isEqualTo("pm-1");
        provider.verify(postRequestedFor(urlEqualTo("/email")).withHeader("X-Postmark-Server-Token", equalTo("pm_token")));
    }

    @Test
    void anOutageIsRetryable() {
        provider.stubFor(post("/emails").willReturn(serviceUnavailable()));
        assertThat(failure(resend).retryable).isTrue();
    }

    @Test
    void throttlingIsRetryable() {
        provider.stubFor(post("/emails").willReturn(aResponse().withStatus(429)));
        assertThat(failure(resend).retryable).isTrue();
    }

    @Test
    void aRefusedMessageIsNotRetried() {
        provider.stubFor(post("/emails").willReturn(aResponse().withStatus(422).withBody("{\"message\":\"invalid to\"}")));
        EmailSendException e = failure(resend);
        assertThat(e.retryable).isFalse();
        assertThat(e.getMessage()).contains("HTTP 422");
    }

    @Test
    void postmarksErrorCodeInA200IsARefusal() {
        provider.stubFor(post("/email").willReturn(okJson("{\"ErrorCode\":300,\"Message\":\"Invalid email request\"}")));
        assertThat(failure(postmark).retryable).isFalse();
    }

    @Test
    void anAcceptedMessageWithoutAnIdIsAFailure() {
        provider.stubFor(post("/emails").willReturn(okJson("{}")));
        assertThat(failure(resend).getMessage()).contains("no id");
    }

    @Test
    void anUnreachableProviderIsRetryable() {
        MailApi gone = new MailApi.Resend(http, "re_key", "http://127.0.0.1:1/emails");
        assertThat(failure(gone).retryable).isTrue();
    }

    private static EmailSendException failure(MailApi api) {
        EmailSendException e = catchThrowableOfType(EmailSendException.class,
                () -> api.send(message(), "no-reply@asset.test", "Point Register"));
        assertThat(e).isNotNull();
        return e;
    }

    private static EmailPram message() {
        EmailPram p = new EmailPram();
        p.setTo(new String[]{"ama@example.test"});
        p.setSubject("Your code");
        p.setTextContent("Your code is 123456.");
        return p;
    }
}
