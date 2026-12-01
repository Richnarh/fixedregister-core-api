package com.pointregister.finance.application;

import com.pointregister.audit.application.AuditService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.finance.domain.Book;
import com.pointregister.finance.domain.OpeningBalanceJob;
import com.pointregister.storage.Uploads;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import com.pointregister.utils.RequestContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.*;

/**
 * Opening balances (OPENING_BALANCE_IMPORT): an organisation joining mid-life uploads its assets' accumulated
 * depreciation to the cut-over and its pools' written-down values (the template's two sheets). The file is checked
 * into a job with its report and totals; the import commits only a VALIDATED job, checking it again, and only when the
 * totals match the trial balance figures entered or the difference is accepted with a note. Each asset gets an
 * opening-balance event in its book (FinanceLedger); the first run continues from the month after its last.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class OpeningBalanceService {
    static final String AREA = "finance";
    static final long MAX_BYTES = 10L * 1024 * 1024;

    private final CrudService cs;
    private final Uploads uploads;
    private final FinanceBooks books;
    private final FinanceLedger ledger;
    private final AuditService audit;

    public OpeningBalanceService(CrudService cs, Uploads uploads, FinanceBooks books, FinanceLedger ledger, AuditService audit) {
        this.cs = cs;
        this.uploads = uploads;
        this.books = books;
        this.ledger = ledger;
        this.audit = audit;
    }

    /** {@code cutOver}: yyyy-mm, the last month depreciated before the platform; the trial balance totals when known. */
    public record Upload(String key, String fileName, String cutOver, BigDecimal trialCost, BigDecimal trialAccumulated) {
    }

    public record Commit(Long version, String mismatchNote) {
    }

    public record JobView(UUID id, OpeningBalanceJob.Status status, String fileName, YearMonth cutOver, int assetCount, int poolCount,
                          int errorCount, JsonNode problems, BigDecimal totalCost, BigDecimal totalAccumulated, BigDecimal trialCost,
                          BigDecimal trialAccumulated, boolean matchesTrialBalance, String mismatchNote, int importedCount,
                          OffsetDateTime validatedAt, OffsetDateTime importedAt, OffsetDateTime createdAt, long version) {
    }

    /** {@code GET /finance/opening-balances/template}. */
    public byte[] template() {
        return OpeningSheet.template();
    }

    /** {@code POST /finance/opening-balances/upload-url}: where to upload the .xlsx (at most 10 MB). */
    public Uploads.Ticket ticket(long size) {
        return uploads.ticket(CurrentUser.organisationId(), AREA, Uploads.XLSX, size, MAX_BYTES, Uploads.SPREADSHEET_TYPES);
    }

    /**
     * {@code POST /finance/opening-balances}: confirms the upload, checks it and keeps the job with its report (VALIDATED
     * or INVALID). 400 {@code CUT_OVER_REQUIRED}, {@code AMOUNT_INVALID}.
     */
    @Transactional
    public JobView validate(Upload in) {
        YearMonth cutOver = cutOver(in.cutOver());
        UUID org = CurrentUser.organisationId();
        Uploads.Confirmed file = uploads.confirmFile(org, AREA, in.key(), MAX_BYTES, Set.of(Uploads.XLSX));
        OpeningBalanceJob job = new OpeningBalanceJob();
        job.setId(JavaUtils.genId());
        job.setOrganisationId(org);
        job.setFileKey(file.key());
        job.setFileName(in.fileName() == null || in.fileName().isBlank() ? null
                : in.fileName().trim().substring(0, Math.min(200, in.fileName().trim().length())));
        job.setCutOver(cutOver.atDay(1));
        job.setTrialCost(FinanceRules.money(in.trialCost()));
        job.setTrialAccumulated(FinanceRules.money(in.trialAccumulated()));
        job.setUploadedBy(RequestContext.find().map(RequestContext::userId).orElse(null));
        report(job, check(org, file.key(), cutOver));
        cs.save(job);
        cs.flush();
        return view(job);
    }

    /** {@code GET /finance/opening-balances}: the latest 50. */
    public List<JobView> list() {
        return OpeningBalanceJob.query(cs.getEm()).whereIsNull(OpeningBalanceJob._deletedAt).orderByDesc(OpeningBalanceJob._createdAt)
                .setMaxResults(50).list().stream().map(OpeningBalanceService::view).toList();
    }

    /** {@code GET /finance/opening-balances/{id}}: with its report. 404 {@code IMPORT_NOT_FOUND}. */
    public JobView get(UUID id) {
        return view(job(id));
    }

    /**
     * {@code POST /finance/opening-balances/{id}/commit}: imports a VALIDATED job, checked again first (the register may
     * have changed: nothing is imported and the job turns INVALID with the new report). 409 {@code IMPORT_DONE},
     * {@code IMPORT_NOT_VALIDATED}, {@code TRIAL_BALANCE_MISMATCH} (accept it with {@code mismatchNote}),
     * {@code VERSION_CONFLICT}.
     */
    @Transactional
    public JobView commit(UUID id, Commit in) {
        OpeningBalanceJob job = job(id);
        cs.getEm().refresh(job, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (in == null || in.version() == null || in.version() != job.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This import was changed. Reload it and try again.", "VERSION_CONFLICT");
        }
        if (job.getStatus() == OpeningBalanceJob.Status.IMPORTED) throw new ApiError(HttpStatus.CONFLICT, "This import is done.", "IMPORT_DONE");
        if (job.getStatus() != OpeningBalanceJob.Status.VALIDATED) {
            throw new ApiError(HttpStatus.CONFLICT, "Fix the file and upload it again: it has errors.", "IMPORT_NOT_VALIDATED");
        }
        UUID org = job.getOrganisationId();
        YearMonth cutOver = YearMonth.from(job.getCutOver());
        OpeningBalanceRules.Result result = check(org, job.getFileKey(), cutOver);
        if (!result.valid()) {
            report(job, result);
            cs.save(job);
            cs.flush();
            return view(job);
        }
        boolean matches = OpeningBalanceRules.matches(result.totalCost(), job.getTrialCost())
                && OpeningBalanceRules.matches(result.totalAccumulated(), job.getTrialAccumulated());
        String note = in.mismatchNote() == null || in.mismatchNote().isBlank() ? null : in.mismatchNote().trim();
        if (!matches && note == null) {
            throw new ApiError(HttpStatus.CONFLICT, "The totals do not match the trial balance: fix the file, or accept the difference with a note.",
                    "TRIAL_BALANCE_MISMATCH", Map.of("totalCost", result.totalCost(), "trialCost", String.valueOf(job.getTrialCost()),
                    "totalAccumulated", result.totalAccumulated(), "trialAccumulated", String.valueOf(job.getTrialAccumulated())));
        }
        for (OpeningBalanceRules.AssetRow r : result.assets()) ledger.openingBalance(org, r.assetId(), r.opening());
        for (OpeningBalanceRules.PoolRow p : result.pools()) ledger.poolOpening(org, p.graClass(), p.operation(), p.year(), p.wdv());
        job.setStatus(OpeningBalanceJob.Status.IMPORTED);
        job.setImportedCount(result.assets().size());
        job.setImportedAt(AppTime.now());
        if (!matches) job.setMismatchNote(note.length() > 2000 ? note.substring(0, 2000) : note);
        cs.save(job);
        cs.flush();
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("assets", result.assets().size());
        changes.put("pools", result.pools().size());
        changes.put("cutOver", cutOver.toString());
        changes.put("totalCost", result.totalCost());
        changes.put("totalAccumulated", result.totalAccumulated());
        if (!matches) changes.put("mismatchNote", job.getMismatchNote());
        audit.record(org, CurrentUser.id(), "OPENING_BALANCES_IMPORTED", "opening_balance_job", job.getId(), changes);
        return view(job);
    }

    // ---- helpers

    /** Reads the file and checks it against the register (assets by code or tag, and whether already depreciated). */
    private OpeningBalanceRules.Result check(UUID org, String key, YearMonth cutOver) {
        OpeningSheet.Parsed parsed = OpeningSheet.read(uploads.read(org, AREA, key));
        books.sync(org, null);
        Book acc = books.book(org, Book.Type.ACCOUNTING);
        Map<String, OpeningBalanceRules.Known> byCode = new HashMap<>();
        cs.sql("""
                        SELECT a.id, a.code, a.tag_code,
                               (ab.months_charged > 0 OR ab.depreciated_to IS NOT NULL
                                OR EXISTS (SELECT 1 FROM value_adjustment v WHERE v.asset_book_id = ab.id)) AS started
                        FROM asset a LEFT JOIN asset_book ab ON ab.asset_id = a.id AND ab.book_id = :book AND ab.deleted_at IS NULL
                        WHERE a.organisation_id = :org AND a.deleted_at IS NULL AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')""")
                .param("org", org).param("book", acc.getId())
                .list(r -> new Object[]{r.get(0), r.get(1), r.get(2), r.get(3)})
                .forEach(r -> {
                    OpeningBalanceRules.Known k = new OpeningBalanceRules.Known((UUID) r[0], Boolean.TRUE.equals(r[3]));
                    if (r[2] != null) byCode.putIfAbsent(r[2].toString().toLowerCase(Locale.ROOT), k);
                    if (r[1] != null) byCode.put(r[1].toString().toLowerCase(Locale.ROOT), k);
                });
        return OpeningBalanceRules.check(parsed, cutOver, code -> byCode.get(code.toLowerCase(Locale.ROOT)));
    }

    private static void report(OpeningBalanceJob job, OpeningBalanceRules.Result result) {
        job.setStatus(result.valid() ? OpeningBalanceJob.Status.VALIDATED : OpeningBalanceJob.Status.INVALID);
        job.setAssetCount(result.assets().size());
        job.setPoolCount(result.pools().size());
        job.setErrorCount(result.errorCount());
        job.setProblems(JournalWriter.JSON.writeValueAsString(result.problems()));
        job.setTotalCost(result.totalCost());
        job.setTotalAccumulated(result.totalAccumulated());
        job.setValidatedAt(AppTime.now());
    }

    private static YearMonth cutOver(String in) {
        try {
            return YearMonth.parse(in == null ? "" : in.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Give the cut-over month (yyyy-mm): the last month depreciated before the platform.",
                    "CUT_OVER_REQUIRED");
        }
    }

    private OpeningBalanceJob job(UUID id) {
        return cs.findById(OpeningBalanceJob.class, id).filter(j -> j.getDeletedAt() == null)
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Import not found", "IMPORT_NOT_FOUND"));
    }

    static JobView view(OpeningBalanceJob j) {
        boolean matches = OpeningBalanceRules.matches(j.getTotalCost(), j.getTrialCost())
                && OpeningBalanceRules.matches(j.getTotalAccumulated(), j.getTrialAccumulated());
        return new JobView(j.getId(), j.getStatus(), j.getFileName(), YearMonth.from(j.getCutOver()), j.getAssetCount(), j.getPoolCount(),
                j.getErrorCount(), JournalWriter.JSON.readTree(j.getProblems()), j.getTotalCost(), j.getTotalAccumulated(), j.getTrialCost(),
                j.getTrialAccumulated(), matches, j.getMismatchNote(), j.getImportedCount(), j.getValidatedAt(), j.getImportedAt(), j.getCreatedAt(),
                j.getVersion());
    }
}
