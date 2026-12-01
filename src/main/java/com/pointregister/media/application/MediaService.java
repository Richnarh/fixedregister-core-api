package com.pointregister.media.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.media.domain.Media;
import com.pointregister.storage.Uploads;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Photos, short videos and documents. The client asks for an upload ticket, sends the file straight to storage, then
 * confirms it: only then does a row exist, with the checked type, size and SHA-256. A file starts unattached and
 * is seen only by whoever uploaded it; the module that owns a record (see {@link MediaTargets}) attaches it, and from
 * then on whoever can see the record can see the file. Anything else answers 404 {@code MEDIA_NOT_FOUND}.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class MediaService {
    /** The storage area: keys are {@code org/<id>/media/<uuid>.<ext>}. */
    public static final String AREA = "media";
    static final Duration DOWNLOAD_TTL = Duration.ofMinutes(5);

    public record MediaView(UUID id, Media.Kind kind, String contentType, long sizeBytes, String sha256, String fileName,
                            String caption, UUID uploadedBy, String targetType, UUID targetId, OffsetDateTime attachedAt,
                            boolean locked, OffsetDateTime lockedAt, long version, OffsetDateTime createdAt) {
    }

    public record Download(String url, Instant expiresAt) {
    }

    private final CrudService cs;
    private final Uploads uploads;
    private final AccessService access;
    private final List<MediaTargets> targets;
    private final org.springframework.transaction.support.TransactionTemplate writes;

    public MediaService(CrudService cs, Uploads uploads, AccessService access, List<MediaTargets> targets,
                        org.springframework.transaction.PlatformTransactionManager transactions) {
        this.cs = cs;
        this.uploads = uploads;
        this.access = access;
        this.targets = targets;
        this.writes = new org.springframework.transaction.support.TransactionTemplate(transactions);
    }

    // ---- uploading

    /** A pre-signed upload for one file of {@code kind}; nothing is stored until {@link #confirm}. */
    public Uploads.Ticket ticket(Media.Kind kind, String contentType, long size) {
        if (kind == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose photo, video or document.", "KIND_REQUIRED");
        return uploads.ticket(CurrentUser.organisationId(), AREA, contentType, size, MediaRules.maxBytes(kind), MediaRules.types(kind));
    }

    /**
     * Checks the uploaded file (the organisation's own upload key, present, within the kind's size, its first bytes one
     * of the kind's types) and records it. With {@code sha256} from the client, the stored bytes must match it
     * (400 {@code CHECKSUM_MISMATCH}, and the file is removed).
     * <p>
     * The storage work (reading the upload, copying it to its final key) runs outside any transaction, so no database
     * connection is held while bytes move; the row is then written in a short transaction of its own, and the stored
     * object is removed again if that fails.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MediaView confirm(Media.Kind kind, String key, String fileName, String caption, String sha256) {
        if (kind == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose photo, video or document.", "KIND_REQUIRED");
        String expected = MediaRules.checksum(sha256);
        String cleanCaption = caption(caption);
        UUID org = CurrentUser.organisationId();
        Uploads.Confirmed file = uploads.confirmFile(org, AREA, key, MediaRules.maxBytes(kind), MediaRules.types(kind).keySet());
        if (expected != null && !expected.equals(file.sha256())) {
            uploads.delete(file.key());
            throw new ApiError(HttpStatus.BAD_REQUEST, "The file changed on the way: upload it again.", "CHECKSUM_MISMATCH");
        }
        Media media = new Media();
        media.setOrganisationId(org);
        media.setKind(kind);
        media.setContentType(file.contentType());
        media.setSizeBytes(file.size());
        media.setSha256(file.sha256());
        media.setStorageKey(file.key());
        media.setFileName(MediaRules.fileName(fileName));
        media.setCaption(cleanCaption);
        media.setUploadedBy(CurrentUser.id());
        try {
            return writes.execute(status -> {
                cs.save(media);
                cs.flush();
                return view(media);
            });
        } catch (RuntimeException e) {
            // the row was not written: the object this call stored goes too (its key is new, so nothing else uses it)
            uploads.delete(file.key());
            throw e;
        }
    }

    // ---- copies made by the server (a transfer's shared files)

    /**
     * A file the server copied in for the organisation (a transfer's shared file, copied from the sender's storage):
     * stored at a key under the organisation's media prefix, recorded on {@code targetType}/{@code targetId} as uploaded
     * by {@code uploadedBy}. Runs in the caller's transaction, bound to {@code organisationId} (which the system context
     * cannot take from a request). The key and the record's id come from the caller, so a copy made twice is one
     * record.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID recordCopy(UUID organisationId, Media.Kind kind, String contentType, long size, String sha256, String key,
                           String fileName, UUID uploadedBy, String targetType, UUID targetId) {
        MediaRules.requireTargetType(targetType);
        if (!Uploads.isConfirmedKey(organisationId, AREA, key)) throw new IllegalArgumentException("Not a media key of the organisation");
        Media media = new Media();
        media.setId(com.pointregister.utils.JavaUtils.genId());
        media.setOrganisationId(organisationId);
        media.setKind(kind);
        media.setContentType(contentType);
        media.setSizeBytes(size);
        media.setSha256(sha256);
        media.setStorageKey(key);
        media.setFileName(MediaRules.fileName(fileName));
        media.setUploadedBy(uploadedBy);
        media.setTargetType(targetType);
        media.setTargetId(targetId);
        media.setAttachedAt(AppTime.now());
        cs.save(media);
        cs.flush();
        return media.getId();
    }

    /**
     * An upload ticket for a file someone with no sign-in sends to the organisation (a photo on the public fault page):
     * the same checks as a member's upload, for {@code organisationId} named by the caller.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Uploads.Ticket ticketFor(UUID organisationId, Media.Kind kind, String contentType, long size) {
        if (kind == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose photo, video or document.", "KIND_REQUIRED");
        return uploads.ticket(organisationId, AREA, contentType, size, MediaRules.maxBytes(kind), MediaRules.types(kind));
    }

    /**
     * Checks such an upload (the organisation's own upload key, present, within the kind's size, its first bytes one of
     * the kind's types) and moves it to its final key, outside any transaction; the caller then records it with
     * {@link #recordCopy}. 400 or 404 as {@link #confirm}.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Uploads.Confirmed checkUpload(UUID organisationId, Media.Kind kind, String key) {
        return uploads.confirmFile(organisationId, AREA, key, MediaRules.maxBytes(kind), MediaRules.types(kind).keySet());
    }

    /** Removes a stored object that was not recorded after all (its record's transaction failed). */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void discard(String key) {
        uploads.delete(key);
    }

    /** The stored bytes of one of the organisation's media files (its key, as recorded); empty when the object is gone. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public java.util.Optional<byte[]> storedBytes(UUID organisationId, String key) {
        try {
            return java.util.Optional.of(uploads.read(organisationId, AREA, key));
        } catch (ApiError e) {
            return java.util.Optional.empty();
        }
    }

    /** Stores bytes the server made or copied for the organisation at {@code org/<id>/media/<name>}; returns the key. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public String storeBytes(UUID organisationId, String name, byte[] content, String contentType) {
        return uploads.store(organisationId, AREA, name, content, contentType);
    }

    // ---- reading

    public MediaView get(UUID id) {
        return view(getVisible(id));
    }

    /** A link to read the file for five minutes. */
    public Download downloadUrl(UUID id) {
        Media media = getVisible(id);
        String url = uploads.downloadUrl(media.getStorageKey());
        if (url == null) throw new ApiError(HttpStatus.SERVICE_UNAVAILABLE, "Files are not available right now.", "STORAGE_UNAVAILABLE");
        return new Download(url, Instant.now().plus(DOWNLOAD_TTL));
    }

    /** The signed-in person's files not attached to anything yet (newest first), e.g. to finish a form. */
    public List<MediaView> unattached() {
        return Media.query(cs.getEm())
                .where(Media._organisationId, CurrentUser.organisationId())
                .andWhere(Media._uploadedBy, CurrentUser.id())
                .andWhereIsNull(Media._targetId)
                .andWhereIsNull(Media._deletedAt)
                .orderByDesc(Media._createdAt)
                .list().stream().map(this::view).toList();
    }

    // ---- changing

    /** A new caption (empty clears it); refused for a locked file (409 {@code MEDIA_LOCKED}). */
    @Transactional
    public MediaView updateCaption(UUID id, String caption, Long version) {
        Media media = getVisible(id);
        requireEditable(media);
        checkVersion(media, version);
        requireUnlocked(media);
        media.setCaption(caption(caption));
        cs.save(media);
        cs.flush();
        return view(media);
    }

    /** Removes a file that is not locked; its object goes once the removal commits. */
    @Transactional
    public void delete(UUID id, Long version) {
        Media media = getVisible(id);
        requireEditable(media);
        checkVersion(media, version);
        requireUnlocked(media);
        media.setDeletedAt(AppTime.now());
        cs.save(media);
        cs.flush();
        String key = media.getStorageKey();
        afterCommit(() -> uploads.delete(key));
    }

    // ---- for the modules that own records

    /**
     * Attaches a file to a record the caller has already checked is within reach. The file must be the
     * organisation's, confirmed, not removed, and either unattached and uploaded by the signed-in person, or already
     * on that same record (then nothing changes). 404 {@code MEDIA_NOT_FOUND} otherwise; 409 {@code MEDIA_ATTACHED} if
     * it is on another record. {@code lock} makes it evidence: never changed, moved or removed again.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public MediaView attach(UUID mediaId, String targetType, UUID targetId, boolean lock) {
        MediaRules.requireTargetType(targetType);
        Objects.requireNonNull(targetId, "targetId");
        Media media = find(mediaId);
        if (media == null || (!media.isAttached() && !media.getUploadedBy().equals(CurrentUser.id()))) throw notFound(mediaId);
        if (media.isAttached()) {
            if (!targetType.equals(media.getTargetType()) || !targetId.equals(media.getTargetId())) {
                // a file on a record the caller cannot see does not exist for them
                if (!visible(media)) throw notFound(mediaId);
                throw new ApiError(HttpStatus.CONFLICT, "This file is already attached elsewhere.", "MEDIA_ATTACHED");
            }
        } else {
            media.setTargetType(targetType);
            media.setTargetId(targetId);
            media.setAttachedAt(AppTime.now());
        }
        if (lock && !media.isLocked()) {
            media.setLocked(true);
            media.setLockedAt(AppTime.now());
        }
        cs.save(media);
        cs.flush();
        return view(media);
    }

    /** The files on a record the caller has already checked is within reach, oldest first. */
    public List<MediaView> listFor(String targetType, UUID targetId) {
        MediaRules.requireTargetType(targetType);
        return Media.query(cs.getEm())
                .where(Media._organisationId, CurrentUser.organisationId())
                .andWhere(Media._targetType, targetType)
                .andWhere(Media._targetId, targetId)
                .andWhereIsNull(Media._deletedAt)
                .orderByAsc(Media._createdAt)
                .list().stream().map(this::view).toList();
    }

    // ---- for reports and exports

    /**
     * The bytes of the record's first photo that a PDF can draw (PNG or JPEG), oldest first; empty when it has none or
     * storage cannot be read. The caller has checked the record is within reach.
     */
    public java.util.Optional<byte[]> firstDrawablePhoto(String targetType, UUID targetId) {
        MediaRules.requireTargetType(targetType);
        return Media.query(cs.getEm())
                .where(Media._organisationId, CurrentUser.organisationId())
                .andWhere(Media._targetType, targetType)
                .andWhere(Media._targetId, targetId)
                .andWhere(Media._kind, Media.Kind.PHOTO)
                .andWhereIsNull(Media._deletedAt)
                .orderByAsc(Media._createdAt)
                .list().stream()
                .filter(m -> "image/png".equals(m.getContentType()) || "image/jpeg".equals(m.getContentType()))
                .findFirst()
                .flatMap(m -> {
                    try {
                        return java.util.Optional.of(uploads.read(m.getOrganisationId(), AREA, m.getStorageKey()));
                    } catch (RuntimeException e) {
                        return java.util.Optional.empty();
                    }
                });
    }

    /**
     * Every attached file of the organisation, a batch at a time ({@code after} the last id seen, at most {@code limit});
     * for the full data export only (the whole organisation, no reach check). Read each one's bytes with
     * {@link #exportContent}, one at a time.
     */
    public List<MediaView> exportBatch(UUID after, int limit) {
        var q = Media.query(cs.getEm())
                .where(Media._organisationId, CurrentUser.organisationId())
                .andWhereIsNull(Media._deletedAt)
                .andWhereIsNotNull(Media._targetId);
        if (after != null) q.andWhere(Media._id, ">", after);
        return q.orderByAsc(Media._id).setMaxResults(limit).list().stream().map(this::view).toList();
    }

    /** One file's bytes for the full data export; null when it cannot be read. */
    public byte[] exportContent(UUID mediaId) {
        Media m = find(mediaId);
        if (m == null || !m.getOrganisationId().equals(CurrentUser.organisationId())) return null;
        try {
            return uploads.read(m.getOrganisationId(), AREA, m.getStorageKey());
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---- helpers

    private Media find(UUID id) {
        if (id == null) return null;
        Media media = cs.findById(Media.class, id).orElse(null);
        return media == null || media.getDeletedAt() != null ? null : media;
    }

    /** The file, if the signed-in person may see it: their own unattached upload, or on a record they can see. */
    Media getVisible(UUID id) {
        Media media = find(id);
        if (media == null || !visible(media)) throw notFound(id);
        return media;
    }

    boolean visible(Media media) {
        if (!media.isAttached()) return media.getUploadedBy().equals(CurrentUser.id());
        return targets.stream()
                .filter(t -> t.types().contains(media.getTargetType()))
                .anyMatch(t -> t.canSee(media.getTargetType(), media.getTargetId()));
    }

    /** Your own unattached upload, or ASSET_EDIT for a file on a record. */
    private void requireEditable(Media media) {
        if (media.isAttached() && !access.can("ASSET_EDIT")) {
            throw new ApiError(HttpStatus.FORBIDDEN, "You do not have permission to change this file.", "FORBIDDEN");
        }
    }

    private static void requireUnlocked(Media media) {
        if (media.isLocked()) {
            throw new ApiError(HttpStatus.CONFLICT, "This file is evidence and can no longer be changed.", "MEDIA_LOCKED");
        }
    }

    /** Writes send the version they read: 400 {@code VERSION_REQUIRED} without one, 409 {@code VERSION_CONFLICT} when stale. */
    static void checkVersion(Media media, Long version) {
        if (version == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        }
        if (version != media.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This file was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
    }

    static String caption(String caption) {
        String value = JavaUtils.trimToNull(caption);
        if (value != null && value.length() > 500) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Keep the caption under 500 characters.", "CAPTION_TOO_LONG");
        }
        return value;
    }

    private static ApiError notFound(UUID id) {
        return new ApiError(HttpStatus.NOT_FOUND, "File not found with id: " + id, "MEDIA_NOT_FOUND");
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }


    MediaView view(Media m) {
        return new MediaView(m.getId(), m.getKind(), m.getContentType(), m.getSizeBytes(), m.getSha256(), m.getFileName(),
                m.getCaption(), m.getUploadedBy(), m.getTargetType(), m.getTargetId(), m.getAttachedAt(), m.isLocked(),
                m.getLockedAt(), m.getVersion(), m.getCreatedAt());
    }
}
