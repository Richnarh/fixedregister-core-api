package com.pointregister.notification;

import com.pointregister.exception.ApiError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The application's SMS: phone verification and sign-in codes, sent through {@link SmsSender} once the asking
 * transaction has committed (a rolled-back request sends nothing). Codes are never logged here.
 */
@Service
public class TextMessages {
    private static final Logger log = LoggerFactory.getLogger(TextMessages.class);

    private final SmsSender sender;
    private final String appName;

    public TextMessages(SmsSender sender, @Value("${system.company-name:Point Register}") String appName) {
        this.sender = sender;
        this.appName = appName;
    }

    /** 503 {@code SMS_UNAVAILABLE} before anything is saved when no gateway is configured. */
    public void requireAvailable() {
        if (!sender.available()) {
            throw new ApiError(HttpStatus.SERVICE_UNAVAILABLE, "Text messages are not available right now.", "SMS_UNAVAILABLE");
        }
    }

    public void sendPhoneCode(String toE164, String code) {
        requireAvailable();
        afterCommit(toE164, code + " is your " + appName + " code to verify this phone number. It expires in 5 minutes.");
    }

    public void sendSignInCode(String toE164, String code) {
        requireAvailable();
        afterCommit(toE164, code + " is your " + appName + " sign-in code. It expires in 5 minutes. Never share it.");
    }

    public void sendFactorCode(String toE164, String code) {
        requireAvailable();
        afterCommit(toE164, code + " is your " + appName + " code to turn on text message sign-in codes. It expires in 5 minutes.");
    }

    /**
     * A notice to someone outside the organisation (a public fault reporter): sent only where a gateway is configured
     * and the number reads as E.164 once spaces and dashes are taken out; otherwise nothing is sent. Never throws.
     */
    public void sendNotice(String phone, String text) {
        if (phone == null || !sender.available()) return;
        String e164 = phone.replaceAll("[\\s()-]", "");
        if (!e164.matches("^\\+[1-9]\\d{7,14}$")) return;
        afterCommit(e164, text);
    }

    /** +233241234567 becomes +233 *** **67. */
    public static String mask(String e164) {
        if (e164 == null || e164.length() < 6) return "***";
        return e164.substring(0, 4) + " *** **" + e164.substring(e164.length() - 2);
    }

    private static final java.util.concurrent.ExecutorService SENDER = java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "sms-sender");
        t.setDaemon(true);
        return t;
    });

    private void afterCommit(String to, String text) {
        Runnable send = () -> SENDER.execute(() -> {
            try {
                sender.send(to, text);
            } catch (RuntimeException e) {
                // after commit: the code is saved, so the person can ask again; the failure is logged without the text
                String why = e instanceof HttpSmsSender.SmsSendException ? e.getMessage() : e.getClass().getSimpleName();
                log.warn("SMS to {} could not be sent: {}", mask(to), why);
            }
        });
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }
}
