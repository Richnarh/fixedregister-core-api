package com.fixedregister.identity.application;

import com.fixedregister.identity.domain.UserIdentity.Provider;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Carry-over item 16: staging and production refuse client ids that cannot match a real token's audience. */
class OAuthClientIdCheckTest {

    @Test
    void realLookingIdsPass() {
        assertThatCode(() -> IdTokenVerifier.checkClientIds(Provider.GOOGLE,
                Set.of("123456789012-abc123def456ghi789jkl012mno345pq.apps.googleusercontent.com"))).doesNotThrowAnyException();
        assertThatCode(() -> IdTokenVerifier.checkClientIds(Provider.APPLE,
                Set.of("com.example.asset.web", "com.example.asset"))).doesNotThrowAnyException();
    }

    @Test
    void wrongShapesAreRefused() {
        // the client secret's prefix, a project id, a typo in the domain
        for (String id : new String[]{"GOCSPX-abc123", "asset-register-prod", "1234-abc.apps.googleusercontent.co"}) {
            assertThatThrownBy(() -> IdTokenVerifier.checkClientIds(Provider.GOOGLE, Set.of(id)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("GOOGLE_CLIENT_IDS");
        }
        // the Team ID, a key id, a single word, a Google id pasted in the Apple variable
        for (String id : new String[]{"A1B2C3D4E5", "ABCDEFGHIJ", "asset", "1234-abc.apps.googleusercontent.com"}) {
            assertThatThrownBy(() -> IdTokenVerifier.checkClientIds(Provider.APPLE, Set.of(id)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("APPLE_CLIENT_IDS");
        }
    }

    @Test
    void deployedProfilesCheckAtStartupAndLocalDoesNot() {
        NonceService nonces = null; // not used while constructing
        MockEnvironment local = new MockEnvironment();
        assertThatCode(() -> verifier("test-client", "https://example.test/keys", true, nonces, local)).doesNotThrowAnyException();

        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");
        assertThatThrownBy(() -> verifier("test-client", "https://example.test/keys", true, nonces, prod))
                .hasMessageContaining("GOOGLE_CLIENT_IDS");
        String real = "123456789012-abc123.apps.googleusercontent.com";
        assertThatThrownBy(() -> verifier(real, "http://example.test/keys", true, nonces, prod))
                .hasMessageContaining("https");
        assertThatThrownBy(() -> verifier(real, "https://example.test/keys", false, nonces, prod))
                .hasMessageContaining("require-nonce");
        // nothing configured: allowed (the provider is simply off, with a warning)
        assertThatCode(() -> verifier("", "https://example.test/keys", true, nonces, prod)).doesNotThrowAnyException();
        assertThatCode(() -> verifier(real, "https://example.test/keys", true, nonces, prod)).doesNotThrowAnyException();
    }

    private static IdTokenVerifier verifier(String googleIds, String jwks, boolean requireNonce, NonceService nonces,
                                            MockEnvironment env) {
        return new IdTokenVerifier(googleIds, jwks, "https://accounts.google.com", "", "https://appleid.apple.com/auth/keys",
                "https://appleid.apple.com", requireNonce, nonces, env);
    }
}
