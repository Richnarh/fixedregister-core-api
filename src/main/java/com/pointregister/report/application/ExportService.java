package com.pointregister.report.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.report.domain.DataExport;
import com.pointregister.storage.Uploads;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Full data exports: everything of the organisation as CSV files (one per table) and, when asked, its files (photos and
 * documents), in one ZIP. Built in the background ({@link ExportWorker}) once the request is saved; one at a time per
 * organisation. Only for members who reach every branch and sector (the export is the whole organisation's).
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class ExportService {
    /** An export still running after this long is taken as lost (the app restarted) and shown as failed. */
    static final Duration STALE = Duration.ofHours(2);

    public record ExportView(UUID id, DataExport.Status status, boolean includeMedia, UUID requestedByMembershipId,
                             boolean includeAudit, boolean includeMembers, OffsetDateTime requestedAt, OffsetDateTime startedAt,
                             OffsetDateTime finishedAt, Long sizeBytes, Integer tables, Integer files, String error) {
    }

    public record Download(String url, Instant expiresAt) {
    }

    private final CrudService cs;
    private final AccessService access;
    private final Uploads uploads;
    private final ExportWorker worker;

    public ExportService(CrudService cs, AccessService access, Uploads uploads, ExportWorker worker) {
        this.cs = cs;
        this.access = access;
        this.uploads = uploads;
        this.worker = worker;
    }

    /** Asks for an export; it starts once this request is saved. 409 {@code EXPORT_RUNNING} while another is under way. */
    @Transactional
    public ExportView create(Boolean includeMedia) {
        requireWholeOrganisation();
        List<DataExport> open = DataExport.query(cs.getEm())
                .where(DataExport._organisationId, CurrentUser.organisationId())
                .andWhereIn(DataExport._status, List.of(DataExport.Status.QUEUED, DataExport.Status.RUNNING))
                .list();
        for (DataExport e : open) {
            if (!stale(e)) throw new ApiError(HttpStatus.CONFLICT, "An export is already being made.", "EXPORT_RUNNING");
            e.setStatus(DataExport.Status.FAILED);
            e.setFinishedAt(AppTime.now());
            e.setError("Stopped before it finished (the server restarted). Ask for a new export.");
            cs.save(e);
        }
        cs.flush();
        DataExport e = new DataExport();
        e.setOrganisationId(CurrentUser.organisationId());
        e.setIncludeMedia(includeMedia == null || includeMedia);
        // the audit log and the members only for those who may see them on screen
        e.setIncludeAudit(access.can("AUDIT_VIEW"));
        e.setIncludeMembers(access.can("USER_MANAGE"));
        e.setRequestedByMembershipId(CurrentUser.membershipId());
        e.ensureId();
        cs.save(e);
        cs.flush();
        UUID id = e.getId();
        // the worker runs as the person who asked, in their organisation: their security context goes with it
        SecurityContext context = new SecurityContextImpl(SecurityContextHolder.getContext().getAuthentication());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                worker.start(id, context);
            }
        });
        return view(e);
    }

    /** The organisation's exports, newest first (at most 50). */
    public List<ExportView> list() {
        requireWholeOrganisation();
        return DataExport.query(cs.getEm())
                .where(DataExport._organisationId, CurrentUser.organisationId())
                .orderByDesc(DataExport._createdAt)
                .setMaxResults(50)
                .list().stream().map(ExportService::view).toList();
    }

    public ExportView get(UUID id) {
        requireWholeOrganisation();
        return view(find(id));
    }

    /** A short-lived link to the ZIP of a finished export. 409 {@code EXPORT_NOT_READY} before it is done. */
    public Download downloadUrl(UUID id) {
        requireWholeOrganisation();
        DataExport e = find(id);
        if (e.getStatus() != DataExport.Status.DONE) {
            throw new ApiError(HttpStatus.CONFLICT, "This export is not ready.", "EXPORT_NOT_READY");
        }
        String url = uploads.downloadUrl(e.getStorageKey());
        if (url == null) throw new ApiError(HttpStatus.SERVICE_UNAVAILABLE, "Files are not available right now.", "STORAGE_UNAVAILABLE");
        return new Download(url, Instant.now().plus(Duration.ofMinutes(15)));
    }

    private DataExport find(UUID id) {
        return cs.findById(DataExport.class, id).filter(x -> x.getDeletedAt() == null)
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Export not found with id: " + id, "EXPORT_NOT_FOUND"));
    }

    /** The whole organisation's data: 403 {@code WHOLE_ORGANISATION_ONLY} for a member limited to some branches or sectors. */
    private void requireWholeOrganisation() {
        if (!access.scope().all() || !access.sectorScope().all()) {
            throw new ApiError(HttpStatus.FORBIDDEN, "A full export covers the whole organisation: it is for members who reach "
                    + "every branch and sector.", "WHOLE_ORGANISATION_ONLY");
        }
    }

    /**
     * Lost: running longer than {@link #STALE} (the server restarted mid-way), or queued longer than {@link #STALE_QUEUED}
     * (it never started). A lost job that wakes up later does not run: the worker starts only a QUEUED job.
     */
    static boolean stale(DataExport e) {
        if (e.getStatus() == DataExport.Status.RUNNING) {
            OffsetDateTime since = e.getStartedAt() != null ? e.getStartedAt() : e.getCreatedAt();
            return since != null && since.plus(STALE).isBefore(AppTime.now());
        }
        return e.getCreatedAt() != null && e.getCreatedAt().plus(STALE_QUEUED).isBefore(AppTime.now());
    }

    /** A queued export that has not started after this long is taken as lost. */
    static final Duration STALE_QUEUED = Duration.ofHours(6);

    static ExportView view(DataExport e) {
        boolean lost = (e.getStatus() == DataExport.Status.QUEUED || e.getStatus() == DataExport.Status.RUNNING) && stale(e);
        return new ExportView(e.getId(), lost ? DataExport.Status.FAILED : e.getStatus(), e.isIncludeMedia(),
                e.getRequestedByMembershipId(), e.isIncludeAudit(), e.isIncludeMembers(), e.getCreatedAt(), e.getStartedAt(), e.getFinishedAt(), e.getSizeBytes(), e.getTables(),
                e.getFiles(), lost ? "Stopped before it finished (the server restarted). Ask for a new export." : e.getError());
    }
}
