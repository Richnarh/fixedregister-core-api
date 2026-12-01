package com.pointregister.transfer.application;

import com.pointregister.access.domain.Membership;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.media.application.MediaService;
import com.pointregister.media.domain.Media;
import com.pointregister.transfer.domain.OrgTransfer;
import com.pointregister.transfer.domain.OrgTransferFile;
import com.pointregister.transfer.domain.OrgTransferItem;
import com.pointregister.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;

/**
 * Copies a completed transfer's shared files to the receiver: each file the sender shared of an asset that arrived
 * becomes the receiver's own media record on its new asset, with its own copy of the bytes (each side may then delete
 * its own copy without touching the other's).
 * <ol>
 *   <li>The sender's record of the file is read bound to the sender; the bytes are read and written outside any
 *       transaction, and checked against the checksum the transfer recorded when the file was chosen.</li>
 *   <li>The receiver's record is written bound to the receiver, with the file marked COPIED, in one transaction. The
 *       copy's key and record follow from the transfer's file, so running it twice never makes a second copy.</li>
 *   <li>A failure is retried with back-off ({@link #backoffMinutes}), up to {@value #MAX_ATTEMPTS} attempts; then the
 *       file is FAILED ("File not copied") until the receiver retries it. A file the sender has removed since cannot
 *       be copied: FAILED at once.</li>
 * </ol>
 * It runs with no signed-in person: {@code org_transfer_files_due} (V46) names the transfers with files due.
 */
@Component
class TransferFileCopier {
    private static final Logger log = LoggerFactory.getLogger(TransferFileCopier.class);
    static final int MAX_ATTEMPTS = 10;

    private final CrudService cs;
    private final MediaService media;
    private final TransferNotifications notifications;
    private final TransactionTemplate tx;

    TransferFileCopier(CrudService cs, MediaService media, TransferNotifications notifications, PlatformTransactionManager tm) {
        this.cs = cs;
        this.media = media;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT2M")
    void run() {
        copyDue(AppTime.now());
    }

    private record Due(UUID transferId, UUID sender, UUID receiver) {
    }

    /** Copies every file due now; returns how many were copied. */
    int copyDue(OffsetDateTime now) {
        List<Due> due = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT transfer_id, sender_org_id, receiver_org_id FROM org_transfer_files_due(:at, 50)")
                .param("at", now)
                .list(r -> new Due((UUID) r.get(0), (UUID) r.get(1), (UUID) r.get(2)))));
        int copied = 0;
        for (Due d : due == null ? List.<Due>of() : due) {
            List<UUID> files = SystemContext.run(() -> tx.execute(s -> {
                TenantSession.bind(cs.getEm(), d.receiver(), null);
                return OrgTransferFile.query(cs.getEm()).where(OrgTransferFile._transferId, d.transferId())
                        .andWhere(OrgTransferFile._copyStatus, OrgTransferFile.CopyStatus.PENDING)
                        .andWhereIsNull(OrgTransferFile._deletedAt).list().stream()
                        .filter(f -> f.getNextAttemptAt() != null && !f.getNextAttemptAt().isAfter(now))
                        .map(OrgTransferFile::getId).toList();
            }));
            for (UUID file : files == null ? List.<UUID>of() : files) {
                try {
                    if (copy(file, d.sender(), d.receiver())) copied++;
                } catch (RuntimeException e) {
                    log.warn("Transfer file copy failed unexpectedly: {}", e.getClass().getSimpleName());
                }
            }
        }
        return copied;
    }

    /** What the receiver's side needs to copy one file, read bound to the receiver. */
    private record Target(OrgTransferFile file, UUID assetId, UUID uploadedBy) {
    }

    /** The sender's record of the file, read bound to the sender. */
    private record Source(String key, String sha256, String contentType, long size, boolean removed) {
    }

    /**
     * Copies one file of a completed transfer (the sender's and the receiver's organisation given); true when it is
     * copied now. A file already copied, or not (or no longer) due a copy, is left as it is.
     */
    boolean copy(UUID fileId, UUID sender, UUID receiver) {
        Target target = SystemContext.run(() -> tx.execute(s -> {
            TenantSession.bind(cs.getEm(), receiver, null);
            OrgTransferFile f = cs.findById(OrgTransferFile.class, fileId).orElse(null);
            if (f == null || f.getDeletedAt() != null || f.getCopyStatus() != OrgTransferFile.CopyStatus.PENDING) return null;
            OrgTransfer t = cs.findById(OrgTransfer.class, f.getTransferId()).orElse(null);
            OrgTransferItem item = cs.findById(OrgTransferItem.class, f.getItemId()).orElse(null);
            if (t == null || t.getStatus() != OrgTransfer.Status.COMPLETED || item == null || item.getTargetAssetId() == null) return null;
            return new Target(f, item.getTargetAssetId(), uploader(t));
        }));
        if (target == null) return false;
        OrgTransferFile f = target.file();
        Source source = SystemContext.run(() -> tx.execute(s -> {
            TenantSession.bind(cs.getEm(), sender, null);
            Media m = cs.findById(Media.class, f.getSourceMediaId()).orElse(null);
            if (m == null || m.getDeletedAt() != null) return new Source(null, null, null, 0, true);
            return new Source(m.getStorageKey(), m.getSha256(), m.getContentType(), m.getSizeBytes(), false);
        }));
        if (source == null || source.removed()) {
            fail(fileId, receiver, "The sender removed the file before it was copied.", true);
            return false;
        }
        String key;
        try {
            byte[] bytes = media.storedBytes(sender, source.key()).orElse(null);
            if (bytes == null) {
                fail(fileId, receiver, "The sender's file could not be read.", false);
                return false;
            }
            String expected = f.getChecksum() != null ? f.getChecksum() : source.sha256();
            if (!sha256(bytes).equalsIgnoreCase(expected)) {
                fail(fileId, receiver, "The file changed on the way (checksum mismatch).", false);
                return false;
            }
            key = media.storeBytes(receiver, copyName(fileId, source.key()), bytes, source.contentType());
        } catch (RuntimeException e) {
            fail(fileId, receiver, "Storage error: " + e.getClass().getSimpleName(), false);
            return false;
        }
        Boolean done = SystemContext.run(() -> tx.execute(s -> {
            TenantSession.bind(cs.getEm(), receiver, null);
            OrgTransferFile locked = cs.getEm().find(OrgTransferFile.class, fileId, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            // another run copied it meanwhile: its record stands (the bytes were written to the same key)
            if (locked == null || locked.getCopyStatus() == OrgTransferFile.CopyStatus.COPIED) return false;
            UUID mediaId = media.recordCopy(receiver, Media.Kind.valueOf(locked.getKind()), source.contentType(), source.size(),
                    source.sha256(), key, locked.getLabel(), target.uploadedBy(), "asset", target.assetId());
            locked.setTargetMediaId(mediaId);
            locked.setCopyStatus(OrgTransferFile.CopyStatus.COPIED);
            locked.setLastError(null);
            locked.setNextAttemptAt(null);
            cs.save(locked);
            cs.flush();
            settled(locked.getTransferId());
            return true;
        }));
        return Boolean.TRUE.equals(done);
    }

    /** Records a failed attempt: retried later with back-off, or FAILED after the last attempt (or at once when it cannot succeed). */
    private void fail(UUID fileId, UUID receiver, String error, boolean permanent) {
        SystemContext.run(() -> tx.execute(s -> {
            TenantSession.bind(cs.getEm(), receiver, null);
            OrgTransferFile f = cs.getEm().find(OrgTransferFile.class, fileId, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            if (f == null || f.getCopyStatus() != OrgTransferFile.CopyStatus.PENDING) return null;
            int attempts = f.getAttempts() + 1;
            f.setAttempts(attempts);
            f.setLastError(error);
            boolean failed = permanent || attempts >= MAX_ATTEMPTS;
            if (failed) {
                f.setCopyStatus(OrgTransferFile.CopyStatus.FAILED);
                f.setNextAttemptAt(null);
            } else {
                f.setNextAttemptAt(AppTime.now().plusMinutes(backoffMinutes(attempts)));
            }
            cs.save(f);
            cs.flush();
            if (failed) settled(f.getTransferId());
            return null;
        }));
    }

    /**
     * Once no file of the transfer waits any more: both sides hear that every file is copied, or how many were not.
     * Bound to the receiver, in the transaction that settled the last one (sent after it commits).
     */
    private void settled(UUID transferId) {
        List<OrgTransferFile> files = OrgTransferFile.query(cs.getEm()).where(OrgTransferFile._transferId, transferId)
                .andWhereIsNull(OrgTransferFile._deletedAt).list().stream()
                .filter(x -> x.getCopyStatus() != OrgTransferFile.CopyStatus.PENDING || x.getNextAttemptAt() != null).toList();
        if (files.stream().anyMatch(x -> x.getCopyStatus() == OrgTransferFile.CopyStatus.PENDING)) return;
        long failed = files.stream().filter(x -> x.getCopyStatus() == OrgTransferFile.CopyStatus.FAILED).count();
        OrgTransfer t = cs.findById(OrgTransfer.class, transferId).orElse(null);
        if (t == null) return;
        notifications.onEvent(t, failed == 0 ? "FILES_COPIED" : "FILES_FAILED", Map.of("failed", failed));
    }

    /** The receiver's member the copies are recorded as uploaded by: whoever accepted the transfer. Bound to the receiver. */
    private UUID uploader(OrgTransfer t) {
        Membership m = t.getAcceptedByMembershipId() == null ? null : cs.findById(Membership.class, t.getAcceptedByMembershipId()).orElse(null);
        if (m == null) throw new IllegalStateException("A completed transfer has its accepter");
        return m.getUserId();
    }

    /** Minutes before the next attempt after {@code attempts} failures: 1, 2, 4 ... capped at 6 hours. */
    static long backoffMinutes(int attempts) {
        return Math.min(360L, 1L << Math.min(Math.max(attempts - 1, 0), 9));
    }

    /** The copy's file name: the transfer file's id, with the source's extension. */
    static String copyName(UUID fileId, String sourceKey) {
        String ext = "";
        int dot = sourceKey == null ? -1 : sourceKey.lastIndexOf('.');
        if (dot >= 0 && dot > sourceKey.lastIndexOf('/')) {
            String e = sourceKey.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (e.matches("[a-z0-9]{1,8}")) ext = "." + e;
        }
        return "transfer-" + fileId + ext;
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
