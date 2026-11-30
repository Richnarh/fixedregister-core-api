package com.pointregister.notification;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The SMSOnlineGH sender against a WireMock gateway: no Spring, no database. */
class SmsOnlineGhSenderTest {
    static WireMockServer gateway;

    @BeforeAll
    static void start() {
        gateway = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
        gateway.start();
    }

    @AfterAll
    static void stop() {
        gateway.stop();
    }

    @BeforeEach
    void reset() {
        gateway.resetAll();
    }

    SmsOnlineGhSender sender() {
        return new SmsOnlineGhSender(gateway.baseUrl() + "/", "test-key", "Bluekios");
    }

    @Test
    void aMessageIsSentAsTheBluekiosApiSendsIt() {
        gateway.stubFor(post(SmsOnlineGhSender.SEND_PATH).willReturn(okJson("{\"handshake\": {\"id\": 0, \"label\": \"HSHK_OK\"}}")));
        sender().send("+233241234567", "Your code is 123456");
        gateway.verify(postRequestedFor(urlEqualTo(SmsOnlineGhSender.SEND_PATH))
                .withHeader("Authorization", equalTo("key test-key"))
                .withRequestBody(equalToJson("{\"text\": \"Your code is 123456\", \"type\": 0, \"sender\": \"Bluekios\", "
                        + "\"destinations\": [\"233241234567\"]}")));
    }

    @Test
    void aRefusalInsideAn200IsAFailure() {
        gateway.stubFor(post(SmsOnlineGhSender.SEND_PATH).willReturn(okJson("{\"handshake\": {\"id\": 1401, \"label\": \"HSHK_ERR_UA_AUTH\"}}")));
        assertThatThrownBy(() -> sender().send("+233241234567", "Your code is 123456"))
                .isInstanceOf(HttpSmsSender.SmsSendException.class)
                .hasMessageContaining("HSHK_ERR_UA_AUTH")
                .hasMessageNotContaining("123456");
    }

    @Test
    void anErrorStatusOrNoAnswerIsAFailure() {
        gateway.stubFor(post(SmsOnlineGhSender.SEND_PATH).willReturn(serviceUnavailable()));
        assertThatThrownBy(() -> sender().send("+233241234567", "x")).hasMessageContaining("HTTP 503");
        assertThatThrownBy(() -> new SmsOnlineGhSender("http://127.0.0.1:1", "k", "S").send("+233241234567", "x"))
                .hasMessageContaining("could not be reached");
    }

    @Test
    void handshakeLabelsAreReadSafely() {
        assertThat(SmsOnlineGhSender.handshakeLabel("{\"handshake\":{\"label\":\"HSHK_OK\"}}".getBytes())).isEqualTo("HSHK_OK");
        assertThat(SmsOnlineGhSender.handshakeLabel("{}".getBytes())).isEqualTo("MISSING_HANDSHAKE");
        assertThat(SmsOnlineGhSender.handshakeLabel("not json".getBytes())).isEqualTo("UNREADABLE_RESPONSE");
        assertThat(SmsOnlineGhSender.handshakeLabel(new byte[0])).isEqualTo("UNREADABLE_RESPONSE");
        // a label that is not a short constant is never echoed (it could carry the text)
        assertThat(SmsOnlineGhSender.handshakeLabel("{\"handshake\":{\"label\":\"Your code is 123456\"}}".getBytes()))
                .isEqualTo("UNREADABLE_RESPONSE");
        assertThat(SmsOnlineGhSender.destination("+233241234567")).isEqualTo("233241234567");
        assertThat(SmsOnlineGhSender.destination("233241234567")).isEqualTo("233241234567");
    }

    @Test
    void itNeedsAKeyASenderAndAnHttpUrl() {
        assertThatThrownBy(() -> new SmsOnlineGhSender("https://api.smsonlinegh.com", " ", "Bluekios")).hasMessageContaining("SMS_KEY");
        assertThatThrownBy(() -> new SmsOnlineGhSender("https://api.smsonlinegh.com", "k", "")).hasMessageContaining("sender-id");
        assertThatThrownBy(() -> new SmsOnlineGhSender("ftp://x", "k", "S")).hasMessageContaining("http(s)");
        assertThat(new SmsOnlineGhSender("https://api.smsonlinegh.com/", "k", "S").endpoint().toString())
                .isEqualTo("https://api.smsonlinegh.com/v5/message/sms/send");
    }
}
