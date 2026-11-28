package com.fixedregister.notification;

import com.fixedregister.factory.EmailSendException;
import com.fixedregister.factory.EmailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The application's emails (verification now; invitations and resets later), sent through {@link EmailService}
 * once the transaction that asked for them has committed, so a rolled-back sign-up sends nothing.
 * <p>
 * {@code notification.log-codes=true} (local profile only) also logs codes and links, for working without Mailpit.
 */
@Service
public class Mailer {
    private static final Logger log = LoggerFactory.getLogger(Mailer.class);

    private final EmailService emailService;
    private final String appUrl;
    private final boolean logCodes;

    public Mailer(EmailService emailService,
                  @Value("${app.web-url}") String appUrl,
                  @Value("${notification.log-codes:false}") boolean logCodes) {
        this.emailService = emailService;
        this.appUrl = appUrl;
        this.logCodes = logCodes;
    }

    public void sendEmailVerification(String to, String fullName, String code, String linkToken) {
        String link = appUrl + "/verify-email?token=" + linkToken;
        if (logCodes) log.info("[local] verification code for {}: {} ({})", to, code, link);
        String name = fullName == null || fullName.isBlank() ? "there" : fullName;
        afterCommit(() -> emailService.builder()
                .to(to)
                .subject("Verify your email address")
                .textContent("Hello " + name + ",\n\nYour verification code is " + code + ".\n\n"
                        + "Or open this link: " + link + "\n\nThe code and link are valid for 24 hours.")
                .send());
    }

    private static void afterCommit(Runnable send) {
        Runnable guarded = () -> {
            try {
                send.run();
            } catch (RuntimeException e) {
                // after commit: the change is saved, so a mail failure must not turn the response into an error
                log.warn("Email could not be sent ({}): {}", e instanceof EmailSendException ? "send" : e.getClass().getSimpleName(), e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    guarded.run();
                }
            });
        } else {
            guarded.run();
        }
    }
}
