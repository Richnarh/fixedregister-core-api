package com.pointregister;

import com.pointregister.identity.application.Totp;
import com.pointregister.notification.Mailer;
import com.pointregister.notification.TextMessages;
import com.pointregister.support.ApiClient;
import com.pointregister.support.ApiClient.Response;
import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockReset;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/**
 * Carry-over item 9: phone verification by SMS, SMS and email codes as backups of the authenticator (set up, and
 * used to answer a sign-in challenge), the work email of Apple relay users, and the setup wizard's progress.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PhoneBackupAndSetupTest {
    private static final String PASSWORD = "correct horse battery";
    private static final String EMAIL = "phone.owner@example.test";

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_phone");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
        registry.add("auth.refresh-cookie.secure", () -> "false");
    }

    @LocalServerPort
    int port;

    @MockitoBean(reset = MockReset.NONE)
    Mailer mailer;

    @MockitoBean(reset = MockReset.NONE)
    TextMessages texts;

    @Autowired
    DataSource dataSource;

    ApiClient api;
    JdbcTemplate jdbc;
    String owner;
    String secret;
    String totpId;

    @BeforeAll
    void client() {
        api = new ApiClient(port);
        jdbc = new JdbcTemplate(dataSource);
        owner = api.post("/auth/signup", null, signup("Phone Works", EMAIL)).data().path("accessToken").asString();
    }

    @Test
    @Order(1)
    void setupProgressStartsWithEveryStepOpen() {
        JsonNode progress = api.get("/setup/progress", owner).data();
        assertThat(keys(progress)).containsExactly("phone", "two_factor", "sectors", "organisation_details", "branches",
                "invite_users");
        // a sector is needed before any asset: required, never skippable
        assertThat(step(progress, "sectors").path("skippable").asBoolean()).isFalse();
        assertThat(api.put("/setup/steps/sectors", owner, Map.of("state", "SKIPPED")).error()).isEqualTo("STEP_REQUIRED");
        assertThat(progress.path("percent").asInt()).isZero();
        assertThat(progress.path("finished").asBoolean()).isFalse();
        // no relay address: no work email step, and the endpoint says it is not needed
        assertThat(api.post("/me/work-email", owner, Map.of("email", "work@example.test")).error()).isEqualTo("WORK_EMAIL_NOT_NEEDED");
    }

    @Test
    @Order(2)
    void phoneIsVerifiedBySms() {
        assertThat(api.post("/me/phone", owner, Map.of("phone", "12345")).error()).isEqualTo("PHONE_INVALID");
        assertThat(api.post("/me/phone/verify", owner, Map.of("code", "123456")).error()).isEqualTo("CODE_EXPIRED");

        Response sent = api.post("/me/phone", owner, Map.of("phone", "024 123 4567"));
        assertThat(sent.status()).isEqualTo(200);
        assertThat(sent.data().path("destination").asString()).isEqualTo("+233 *** **67");
        assertThat(sent.data().path("expiresIn").asLong()).isEqualTo(300);
        assertThat(sent.data().path("resendIn").asLong()).isEqualTo(60);
        String code = lastPhoneCode("+233241234567");

        // a resend within 60 seconds waits
        Response again = api.post("/me/phone", owner, Map.of("phone", "0241234567"));
        assertThat(again.status()).isEqualTo(429);
        assertThat(again.raw().headers().firstValue("Retry-After")).isPresent();

        assertThat(api.post("/me/phone/verify", owner, Map.of("code", wrong(code))).error()).isEqualTo("CODE_INVALID");
        JsonNode session = api.post("/me/phone/verify", owner, Map.of("code", code)).data();
        assertThat(session.path("user").path("phoneE164").asString()).isEqualTo("+233241234567");
        assertThat(session.path("user").path("phoneVerified").asBoolean()).isTrue();
        // used: the same code does nothing more
        assertThat(api.post("/me/phone/verify", owner, Map.of("code", code)).error()).isEqualTo("CODE_EXPIRED");
        assertThat(api.post("/me/phone", owner, Map.of("phone", "+233241234567")).error()).isEqualTo("PHONE_ALREADY_VERIFIED");

        JsonNode progress = api.get("/setup/progress", owner).data();
        assertThat(step(progress, "phone").path("done").asBoolean()).isTrue();
        assertThat(progress.path("percent").asInt()).isEqualTo(17);
    }

    @Test
    @Order(3)
    void fiveWrongCodesUseUpAPhoneCode() {
        ageCodes();
        api.post("/me/phone", owner, Map.of("phone", "020 123 4567"));
        String code = lastPhoneCode("+233201234567");
        for (int i = 0; i < 5; i++) {
            assertThat(api.post("/me/phone/verify", owner, Map.of("code", wrong(code))).error()).isEqualTo("CODE_INVALID");
        }
        assertThat(api.post("/me/phone/verify", owner, Map.of("code", code)).error()).isEqualTo("CODE_EXPIRED");
        // the verified number is unchanged
        assertThat(api.get("/me", owner).data().path("user").path("phoneE164").asString()).isEqualTo("+233241234567");
    }

    @Test
    @Order(4)
    void backupsNeedAnAuthenticatorFirst() {
        assertThat(api.post("/me/mfa/sms", owner, null).error()).isEqualTo("AUTHENTICATOR_REQUIRED");

        JsonNode setup = api.post("/me/mfa/totp/setup", owner, null).data();
        secret = setup.path("secret").asString();
        totpId = setup.path("factorId").asString();
        api.post("/me/mfa/totp/confirm", owner, Map.of("code", Totp.code(secret, Totp.step(Instant.now()) - 1)));

        // SMS: a code to the verified phone, confirmed like the phone itself
        JsonNode sms = api.post("/me/mfa/sms", owner, null).data();
        assertThat(sms.path("type").asString()).isEqualTo("SMS");
        assertThat(sms.path("destination").asString()).isEqualTo("+233 *** **67");
        ArgumentCaptor<String> smsCode = ArgumentCaptor.forClass(String.class);
        verify(texts, atLeastOnce()).sendFactorCode(eq("+233241234567"), smsCode.capture());
        assertThat(api.post("/me/mfa/sms/confirm", owner, Map.of("code", wrong(smsCode.getValue()))).error()).isEqualTo("CODE_INVALID");
        JsonNode status = api.post("/me/mfa/sms/confirm", owner, Map.of("code", smsCode.getValue())).data();
        assertThat(status.path("factors").valueStream().filter(f -> f.path("type").asString().equals("SMS")).findFirst().orElseThrow()
                .path("confirmed").asBoolean()).isTrue();
        assertThat(api.post("/me/mfa/sms", owner, null).error()).isEqualTo("FACTOR_EXISTS");

        // email: the address must be verified first
        assertThat(api.post("/me/mfa/email", owner, null).error()).isEqualTo("EMAIL_NOT_VERIFIED");
        ArgumentCaptor<String> verifyCode = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendEmailVerification(eq(EMAIL), any(), verifyCode.capture(), anyString());
        api.post("/auth/email/verify", owner, Map.of("code", verifyCode.getValue()));
        JsonNode email = api.post("/me/mfa/email", owner, null).data();
        assertThat(email.path("destination").asString()).isEqualTo("p***@example.test");
        // deleting the pending factor does not reset the send limits
        assertThat(api.send("DELETE", "/me/mfa/" + email.path("factorId").asString(), owner, Map.of("code", "-"), null).status())
                .isEqualTo(200);
        assertThat(api.post("/me/mfa/email", owner, null).status()).isEqualTo(429);
        ageCodes();
        email = api.post("/me/mfa/email", owner, null).data();
        ArgumentCaptor<String> emailCode = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendFactorCode(eq(EMAIL), any(), emailCode.capture());
        api.post("/me/mfa/email/confirm", owner, Map.of("code", emailCode.getValue()));
        assertThat(api.get("/me/mfa", owner).data().path("factors").size()).isEqualTo(3);

        JsonNode progress = api.get("/setup/progress", owner).data();
        assertThat(step(progress, "two_factor").path("done").asBoolean()).isTrue();
    }

    @Test
    @Order(5)
    void aSignInIsCompletedWithAnSmsOrEmailCode() {
        JsonNode challenge = api.post("/auth/login", null, Map.of("email", EMAIL, "password", PASSWORD)).data();
        assertThat(challenge.path("methods").valueStream().map(JsonNode::asString).toList())
                .containsExactly("totp", "sms", "email", "recovery_code");
        String first = challenge.path("challengeId").asString();

        assertThat(api.post("/auth/mfa/send", null, Map.of("challengeId", first, "method", "pigeon")).error())
                .isEqualTo("METHOD_NOT_AVAILABLE");
        Response sent = api.post("/auth/mfa/send", null, Map.of("challengeId", first, "method", "sms"));
        assertThat(sent.data().path("destination").asString()).isEqualTo("+233 *** **67");
        ArgumentCaptor<String> smsCode = ArgumentCaptor.forClass(String.class);
        verify(texts, atLeastOnce()).sendSignInCode(eq("+233241234567"), smsCode.capture());
        assertThat(api.post("/auth/mfa/send", null, Map.of("challengeId", first, "method", "sms")).status()).isEqualTo(429);

        // a code answers its own challenge only
        String second = api.post("/auth/login", null, Map.of("email", EMAIL, "password", PASSWORD)).data().path("challengeId").asString();
        assertThat(api.post("/auth/mfa/verify", null, Map.of("challengeId", second, "code", smsCode.getValue())).error())
                .isEqualTo("CODE_INVALID");

        JsonNode signedIn = api.post("/auth/mfa/verify", null, Map.of("challengeId", first, "code", smsCode.getValue())).data();
        assertThat(signedIn.path("accessToken").asString()).isNotBlank();
        owner = signedIn.path("accessToken").asString();
        assertThat(api.post("/auth/mfa/verify", null, Map.of("challengeId", first, "code", smsCode.getValue())).error())
                .isEqualTo("MFA_CHALLENGE_INVALID");

        // email codes work the same way
        String third = api.post("/auth/login", null, Map.of("email", EMAIL, "password", PASSWORD)).data().path("challengeId").asString();
        api.post("/auth/mfa/send", null, Map.of("challengeId", third, "method", "email"));
        ArgumentCaptor<String> emailCode = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendSignInCode(eq(EMAIL), any(), emailCode.capture());
        assertThat(api.post("/auth/mfa/verify", null, Map.of("challengeId", third, "code", emailCode.getValue()))
                .data().path("accessToken").asString()).isNotBlank();
    }

    @Test
    @Order(6)
    void aNewPhoneNumberEndsTextMessageCodes() {
        ageCodes();
        api.post("/me/phone", owner, Map.of("phone", "055 123 4567"));
        api.post("/me/phone/verify", owner, Map.of("code", lastPhoneCode("+233551234567")));
        List<String> types = api.get("/me/mfa", owner).data().path("factors").valueStream().map(f -> f.path("type").asString()).toList();
        assertThat(types).containsExactlyInAnyOrder("TOTP", "EMAIL");
        assertThat(api.get("/audit-log?action=PHONE_CHANGED", owner).data().path("pageResult").size()).isEqualTo(1);
    }

    @Test
    @Order(7)
    void removingTheLastAuthenticatorRemovesTheBackups() {
        String code = Totp.code(secret, Totp.step(Instant.now()) + 1);
        JsonNode status = api.send("DELETE", "/me/mfa/" + totpId, owner, Map.of("code", code), null).data();
        assertThat(status.path("enabled").asBoolean()).isFalse();
        assertThat(status.path("factors").size()).isZero();
        assertThat(status.path("recoveryCodesLeft").asInt()).isZero();
    }

    @Test
    @Order(8)
    void stepsCanBeSkippedResumedAndTheBranchReviewConfirmed() {
        assertThat(api.put("/setup/steps/nothing", owner, Map.of("state", "SKIPPED")).error()).isEqualTo("STEP_NOT_FOUND");
        assertThat(api.put("/setup/steps/invite_users", owner, Map.of("state", "DONE")).error()).isEqualTo("STEP_NOT_MARKABLE");

        JsonNode skipped = api.put("/setup/steps/invite_users", owner, Map.of("state", "SKIPPED")).data();
        assertThat(step(skipped, "invite_users").path("skipped").asBoolean()).isTrue();
        assertThat(step(api.put("/setup/steps/invite_users", owner, Map.of("state", "OPEN")).data(), "invite_users")
                .path("skipped").asBoolean()).isFalse();

        assertThat(step(api.put("/setup/steps/branches", owner, Map.of("state", "DONE")).data(), "branches")
                .path("done").asBoolean()).isTrue();
        // the person's own steps are kept on the person
        assertThat(step(api.put("/setup/steps/two_factor", owner, Map.of("state", "SKIPPED")).data(), "two_factor")
                .path("skipped").asBoolean()).isTrue();

        // a required step cannot be skipped: the Owner turns on a policy that covers them (with 2FA on again)
        JsonNode totp = api.post("/me/mfa/totp/setup", owner, null).data();
        secret = totp.path("secret").asString();
        api.post("/me/mfa/totp/confirm", owner, Map.of("code", Totp.code(secret, Totp.step(Instant.now()))));
        String version = api.get("/organisation", owner).data().path("version").asString();
        api.put("/organisation/security-policy", owner, Map.of("mfaPolicy", "ADMINS", "version", Long.parseLong(version)));
        JsonNode twoFactor = step(api.get("/setup/progress", owner).data(), "two_factor");
        assertThat(twoFactor.path("required").asBoolean()).isTrue();
        assertThat(twoFactor.path("skippable").asBoolean()).isFalse();
    }

    @Test
    @Order(9)
    void appleRelayUsersGiveAWorkEmail() {
        String relay = "x7q2m9@privaterelay.appleid.com";
        String token = api.post("/auth/signup", null, signup("Relay Works", relay)).data().path("accessToken").asString();
        JsonNode user = api.get("/me", token).data().path("user");
        assertThat(user.path("workEmailNeeded").asBoolean()).isTrue();
        assertThat(keys(api.get("/setup/progress", token).data())).contains("work_email");

        assertThat(api.post("/me/work-email", token, Map.of("email", "other@privaterelay.appleid.com")).error())
                .isEqualTo("WORK_EMAIL_RELAY");
        Response sent = api.post("/me/work-email", token, Map.of("email", "Ama.Owusu@Example.test"));
        assertThat(sent.data().path("destination").asString()).isEqualTo("a***@example.test");
        assertThat(sent.data().path("expiresIn").asLong()).isEqualTo(900);
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendWorkEmailCode(eq("ama.owusu@example.test"), any(), code.capture());
        assertThat(api.post("/me/work-email/verify", token, Map.of("code", wrong(code.getValue()))).error()).isEqualTo("CODE_INVALID");
        JsonNode session = api.post("/me/work-email/verify", token, Map.of("code", code.getValue())).data();
        assertThat(session.path("user").path("workEmail").asString()).isEqualTo("ama.owusu@example.test");
        assertThat(session.path("user").path("workEmailNeeded").asBoolean()).isFalse();
        assertThat(step(api.get("/setup/progress", token).data(), "work_email").path("done").asBoolean()).isTrue();
        // the relay address heard about the change; notices now go to the work email
        verify(mailer, atLeastOnce()).sendSecurityNotice(eq(relay), any(), contains("work email"));
    }

    // ---- helpers

    private String lastPhoneCode(String phone) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(texts, atLeastOnce()).sendPhoneCode(eq(phone), code.capture());
        return code.getValue();
    }

    /** Makes earlier codes older than the resend wait and the 15-minute window. */
    private void ageCodes() {
        jdbc.update("UPDATE phone_otp SET created_at = created_at - interval '20 minutes'");
        jdbc.update("UPDATE mfa_code SET created_at = created_at - interval '20 minutes'");
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    private static List<String> keys(JsonNode progress) {
        return progress.path("steps").valueStream().map(s -> s.path("key").asString()).toList();
    }

    private static JsonNode step(JsonNode progress, String key) {
        return progress.path("steps").valueStream().filter(s -> s.path("key").asString().equals(key)).findFirst().orElseThrow();
    }

    private static Map<String, Object> signup(String organisation, String email) {
        Map<String, Object> m = new HashMap<>();
        m.put("organisationName", organisation);
        m.put("regionCode", "GA");
        m.put("email", email);
        m.put("password", PASSWORD);
        return m;
    }
}
