package com.pointregister.transfer.api;

import com.pointregister.identity.application.RateLimiter;
import com.pointregister.transfer.application.TransferCertificateService;
import com.pointregister.utils.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.UUID;

/** The transfer certificate (both sides) and its public check page's data (no sign-in, rate-limited). */
@RestController
@NullMarked
@Tag(name = "Transfers")
public class TransferCertificateController {
    private final TransferCertificateService certificates;
    private final RateLimiter limiter;
    private final int checksPerMinute;

    public TransferCertificateController(TransferCertificateService certificates, RateLimiter limiter,
                                         @Value("${transfers.verify-per-minute:30}") int checksPerMinute) {
        this.certificates = certificates;
        this.limiter = limiter;
        this.checksPerMinute = checksPerMinute;
    }

    @GetMapping(value = "/org-transfers/{id}/certificate", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("@access.can('TRANSFER_VIEW')")
    @Operation(summary = "The transfer certificate (PDF) of a completed transfer, the same for both sides; disposition=inline to preview")
    public ResponseEntity<byte[]> certificate(@PathVariable UUID id, @RequestParam(required = false) @Nullable String disposition) {
        TransferCertificateService.Pdf pdf = certificates.certificate(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(("inline".equalsIgnoreCase(disposition) ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(pdf.fileName()).build());
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(pdf.bytes(), headers, HttpStatus.OK);
    }

    @GetMapping("/public/verify/transfer/{publicCode}")
    @Operation(summary = "Public certificate check (no sign-in): the transfer number, date, both organisations' names and the "
            + "number of assets; rate-limited per address")
    public ResponseEntity<ApiResponse<TransferCertificateService.Verification>> verify(@PathVariable String publicCode,
                                                                                    HttpServletRequest http) {
        // before any transaction opens (the limiter uses its own)
        limiter.consume(RateLimiter.bucket("transfer-verify", http.getRemoteAddr()), checksPerMinute, Duration.ofMinutes(1),
                "Too many checks. Try again in a minute.");
        return ResponseEntity.ok(ApiResponse.success("Transfer verified", HttpStatus.OK, certificates.verify(publicCode)));
    }
}
