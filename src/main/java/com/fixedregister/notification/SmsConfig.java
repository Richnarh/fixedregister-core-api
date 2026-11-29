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
 *   <li>{@code http}: a gateway over HTTP ({@link HttpSmsSender}: {@code sms.http.url}, {@code sms.http.api-key},
 *   {@code sms.http.sender-id}); https only in staging and production;</li>
 *   <li>{@code smsonlinegh}: SMSOnlineGH as the bluekios API uses it ({@link SmsOnlineGhSender}:
 *   {@code sms.smsonlinegh.url}, {@code sms.smsonlinegh.api-key} = {@code SMS_KEY}, {@code sms.smsonlinegh.sender-id});
 *   https only in staging and production;</li>
 *   <li>{@code none} (the default): no gateway, so phone verification and SMS codes answer {@code SMS_UNAVAILABLE}.</li>
 * </ul>
 * The chosen gateway's own API is added here as one more provider once it is chosen.
 */
@Configuration
public class SmsConfig {
    private static final Logger log = LoggerFactory.getLogger(SmsConfig.class);

    @Bean
    SmsSender smsSender(@Value("${sms.provider:none}") String provider,
                        @Value("${notification.log-codes:false}") boolean logCodes,
                        @Value("${sms.http.url:}") String httpUrl,
                        @Value("${sms.http.api-key:}") String httpKey,
                        @Value("${sms.http.sender-id:}") String httpSender,
                        @Value("${sms.smsonlinegh.url:https://api.smsonlinegh.com}") String onlineGhUrl,
                        @Value("${sms.smsonlinegh.api-key:}") String onlineGhKey,
                        @Value("${sms.smsonlinegh.sender-id:}") String onlineGhSender, Environment env) {
        return switch (provider.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "log" -> {
                if (env.acceptsProfiles(Profiles.of("staging", "prod", "production"))) {
                    throw new IllegalStateException("sms.provider=log is for local work only; configure a real SMS gateway");
                }
                yield new LogSmsSender(logCodes);
            }
            case "http" -> {
                HttpSmsSender sender = new HttpSmsSender(httpUrl, httpKey, httpSender);
                if (env.acceptsProfiles(Profiles.of("staging", "prod", "production")) && !"https".equals(sender.url().getScheme())) {
                    throw new IllegalStateException("sms.http.url must use https in staging and production");
                }
                log.info("Text messages go through the HTTP gateway at {}", sender.url().getHost());
                yield sender;
            }
            case "smsonlinegh" -> {
                SmsOnlineGhSender sender = new SmsOnlineGhSender(onlineGhUrl, onlineGhKey, onlineGhSender);
                if (env.acceptsProfiles(Profiles.of("staging", "prod", "production")) && !"https".equals(sender.endpoint().getScheme())) {
                    throw new IllegalStateException("sms.smsonlinegh.url must use https in staging and production");
                }
                log.info("Text messages go through SMSOnlineGH at {}", sender.endpoint().getHost());
                yield sender;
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
