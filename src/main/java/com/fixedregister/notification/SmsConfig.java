package com.fixedregister.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Picks the SMS gateway from {@code sms.provider}:
 * <ul>
 *   <li>{@code log}: nothing is sent; the message is logged (local and tests only, refused in staging and production);</li>
 *   <li>{@code none} (the default): no gateway, so phone verification and SMS codes answer {@code SMS_UNAVAILABLE}.</li>
 * </ul>
 * A real gateway is added here as one more provider once it is chosen.
 */
@Configuration
public class SmsConfig {
    private static final Logger log = LoggerFactory.getLogger(SmsConfig.class);

    @Bean
    SmsSender smsSender(@Value("${sms.provider:none}") String provider,
                        @Value("${notification.log-codes:false}") boolean logCodes, Environment env) {
        return switch (provider.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "log" -> {
                if (env.acceptsProfiles(Profiles.of("staging", "prod", "production"))) {
                    throw new IllegalStateException("sms.provider=log is for local work only; configure a real SMS gateway");
                }
                yield new LogSmsSender(logCodes);
            }
            case "none" -> new SmsSender() {
                @Override
                public boolean available() {
                    return false;
                }

                @Override
                public void send(String toE164, String text) {
                    throw new IllegalStateException("no SMS gateway is configured");
                }
            };
            default -> throw new IllegalStateException("Unknown sms.provider: " + provider);
        };
    }

    /**
     * Logs messages instead of sending them. The number is masked; the text (which holds the code) only where
     * {@code notification.log-codes=true}, as in the local profile.
     */
    static final class LogSmsSender implements SmsSender {
        private final boolean logCodes;

        LogSmsSender(boolean logCodes) {
            this.logCodes = logCodes;
        }

        @Override
        public void send(String toE164, String text) {
            if (logCodes) log.info("[local sms] to {}: {}", TextMessages.mask(toE164), text);
            else log.info("[local sms] to {} (text withheld: notification.log-codes is off)", TextMessages.mask(toE164));
        }
    }
}
