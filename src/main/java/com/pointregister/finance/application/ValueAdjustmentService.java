package com.pointregister.finance.application;

import com.pointregister.asset.application.AssetLedger;
import com.pointregister.asset.domain.AssetEventType;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.finance.domain.AssetBook;
import com.pointregister.finance.domain.Book;
import com.pointregister.finance.domain.ValueAdjustment;
import com.pointregister.media.application.MediaService;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import jakarta.persistence.LockModeType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Value adjustments of an asset (VALUE_ADJUST), each with a reason and evidence, kept as history (append-only):
 * <ul>
 *   <li>ADDITION: capitalised cost (both books: the tax book's pool takes it as an addition of the year).</li>
 *   <li>REVALUATION (assets measured at revaluation): accumulated depreciation eliminated, the carrying amount becomes
 *       the revalued amount; an increase goes to the surplus unless it reverses a decrease expensed before, a decrease is
 *       expensed unless it uses up a surplus. Depreciation continues on it over the life left.</li>
 *   <li>IMPAIRMENT, and its reversal up to the value the asset would have had without it.</li>
 *   <li>ESTIMATE_CHANGE: life, residual, method or rate from now on; nothing past is restated.</li>
 * </ul>
 * The accounting effects are journalled at once; a date in a closed month changes nothing posted, the next run picks
 * it up. The asset's timeline gets VALUE_ADJUSTED.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class ValueAdjustmentService {
    static final String MEDIA_TARGET = "value_adjustment";

    private final CrudService cs;
    private final AssetLedger ledger;
    private final FinanceBooks books;
    private final JournalWriter journal;
    private final MediaService media;

    public ValueAdjustmentService(CrudService cs, AssetLedger ledger, FinanceBooks books, JournalWriter journal, MediaService media) {
        this.cs = cs;
        this.ledger = ledger;
        this.books = books;
        this.journal = journal;
        this.media = media;
    }

    /**
     * {@code amount}: an addition or an impairment reversal; {@code newValue}: the revalued or recoverable amount;
     * estimate changes: {@code lifeMonths}, {@code residual}, {@code method}, {@code annualRate}, {@code totalUnits}.
     */
    public record Adjustment(ValueAdjustment.Type type, BigDecimal amount, BigDecimal newValue, LocalDate date, String valuer, String reason,
                             List<UUID> mediaIds, Integer lifeMonths, BigDecimal residual, AssetBook.Method method, BigDecimal annualRate,
                             BigDecimal totalUnits) {
    }

    public record AdjustmentView(UUID id, UUID assetId, UUID bookId, ValueAdjustment.Type type, BigDecimal amount, BigDecimal newValue,
                                 JsonNode oldValues, JsonNode newValues, LocalDate effectiveDate, String valuer, String reason, String sourceType,
                                 UUID sourceId, UUID createdByMembershipId, OffsetDateTime createdAt) {
    }

    /** {@code GET /assets/{id}/value-adjustments}: newest first. */
    public List<AdjustmentView> list(UUID assetId) {
        AssetLedger.AssetRef a = ledger.reachable(assetId);
        return ValueAdjustment.query(cs.getEm()).where(ValueAdjustment._assetId, a.id()).orderByDesc(ValueAdjustment._effectiveDate)
                .thenByDesc(ValueAdjustment._createdAt).list().stream().map(ValueAdjustmentService::view).toList();
    }

    /**
     * {@code POST /assets/{id}/value-adjustments}. 400 {@code TYPE_REQUIRED}, {@code REASON_REQUIRED},
     * {@code EVIDENCE_REQUIRED}, {@code VALUER_REQUIRED}, {@code DATE_INVALID} (in the future), {@code AMOUNT_INVALID},
     * {@code IMPAIRMENT_INVALID}, {@code REVERSAL_INVALID}, {@code LIFE_INVALID}, {@code RESIDUAL_INVALID},
     * {@code OPENING_BALANCE_BY_IMPORT}; 404 {@code ASSET_NOT_FOUND}; 409 {@code COST_MODEL} (revaluation of an asset
     * measured at cost), {@code NOT_CAPITALISED}, {@code ASSET_DISPOSED}.
     */
    @Transactional
    public AdjustmentView adjust(UUID assetId, Adjustment in) {
        // the asset first: another organisation's id is 404 whatever is sent
        ledger.reachable(assetId);
        if (in.type() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the kind of adjustment.", "TYPE_REQUIRED");
        if (in.type() == ValueAdjustment.Type.OPENING_BALANCE) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Opening balances come from the opening balance import.", "OPENING_BALANCE_BY_IMPORT");
        }
        String reason = in.reason() == null || in.reason().isBlank() ? null : in.reason().trim();
        if (reason == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say why.", "REASON_REQUIRED");
        List<UUID> evidence = in.mediaIds() == null ? List.of() : in.mediaIds().stream().filter(Objects::nonNull).distinct().toList();
        if (evidence.isEmpty()) throw new ApiError(HttpStatus.BAD_REQUEST, "Attach the evidence (a valuer's report, an invoice ...).", "EVIDENCE_REQUIRED");
        LocalDate date = in.date() == null ? AppTime.today() : in.date();
        if (date.isAfter(AppTime.today())) throw new ApiError(HttpStatus.BAD_REQUEST, "The date cannot be in the future.", "DATE_INVALID");
        AssetLedger.AssetRef a = ledger.reachable(assetId);
        UUID org = CurrentUser.organisationId();
        books.sync(org, a.id());
        ValueAdjustment v = apply(org, a, in.type(), in, date, reason, null, null);
        for (UUID m : evidence) media.attach(m, MEDIA_TARGET, v.getId(), true);
        return view(v);
    }

    /**
     * An improvement from a work order (Phase 6), capitalised as an addition: no evidence needed beyond the work order;
     * once per work order. In the caller's transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public void capitaliseImprovement(UUID assetId, BigDecimal amount, LocalDate date, UUID workOrderId, String reference) {
        if (amount == null || amount.signum() <= 0) return;
        UUID org = CurrentUser.organisationId();
        books.sync(org, assetId);
        Book acc = books.book(org, Book.Type.ACCOUNTING);
        boolean done = ValueAdjustment.query(cs.getEm()).where(ValueAdjustment._bookId, acc.getId()).andWhere(ValueAdjustment._sourceType, "WORK_ORDER")
                .andWhere(ValueAdjustment._sourceId, workOrderId).count() > 0;
        if (done) return;
        boolean onBooks = AssetBook.query(cs.getEm()).where(AssetBook._assetId, assetId).andWhere(AssetBook._bookId, acc.getId())
                .andWhereIsNull(AssetBook._deletedAt).andWhereNotIn(AssetBook._status, List.of(AssetBook.Status.DISPOSED)).count() > 0;
        if (!onBooks) return;
        AssetLedger.AssetRef a = ledger.find(assetId);
        apply(org, a, ValueAdjustment.Type.ADDITION, new Adjustment(ValueAdjustment.Type.ADDITION, amount, null, date, null,
                "Improvement " + reference, List.of(), null, null, null, null, null), date, "Improvement " + reference, "WORK_ORDER", workOrderId);
    }

    private ValueAdjustment apply(UUID org, AssetLedger.AssetRef a, ValueAdjustment.Type type, Adjustment in, LocalDate date, String reason,
                                  String sourceType, UUID sourceId) {
        Book acc = books.book(org, Book.Type.ACCOUNTING);
        AssetBook ab = locked(a.id(), acc.getId());
        if (ab.getStatus() == AssetBook.Status.DISPOSED) throw new ApiError(HttpStatus.CONFLICT, "This asset was disposed of.", "ASSET_DISPOSED");
        if (!ab.isCapitalised() && type != ValueAdjustment.Type.ADDITION) {
            throw new ApiError(HttpStatus.CONFLICT, "This asset is below the capitalisation threshold: it has no book value.", "NOT_CAPITALISED");
        }
        Map<String, Object> before = snapshot(ab);
        String ref = a.code() == null ? a.name() : a.code();
        List<JournalWriter.Line> jl = new ArrayList<>();
        BigDecimal amount = null;
        BigDecimal newValue = null;
        switch (type) {
            case ADDITION -> {
                amount = positive(in.amount());
                ab.setCost(ab.getCost().add(amount));
                ab.setNbv(ab.getNbv().add(amount));
                ab.setShadowNbv((ab.getShadowNbv() == null ? ab.getNbv().subtract(amount) : ab.getShadowNbv()).add(amount));
                // an asset below the threshold enters the books with its whole cost
                BigDecimal journalled = ab.isCapitalised() ? amount : ab.getCost();
                if (!ab.isCapitalised()) ab.setCapitalised(true);
                if (ab.getStatus() == AssetBook.Status.FULLY_DEPRECIATED) ab.setStatus(AssetBook.Status.ACTIVE);
                jl.add(JournalWriter.Line.debit(JournalWriter.Role.ASSET_COST, journalled, a.id(), a.categoryId(), a.branchId(), ref, "Addition: " + reason));
                jl.add(JournalWriter.Line.credit(JournalWriter.Role.PROCEEDS_CLEARING, journalled, a.id(), a.categoryId(), a.branchId(), ref,
                        "Addition: " + reason));
                // the tax book's cost too: the pool takes it as an addition of the year
                Book tax = books.book(org, Book.Type.TAX);
                AssetBook tb = locked(a.id(), tax.getId());
                Map<String, Object> taxBefore = snapshot(tb);
                tb.setCost(tb.getCost().add(amount));
                tb.setNbv(tb.getNbv().add(amount));
                tb.setCapitalised(true);
                cs.save(tb);
                record(org, a.id(), tax.getId(), tb.getId(), type, amount, null, taxBefore, snapshot(tb), date, null, reason, sourceType, sourceId);
            }
            case REVALUATION -> {
                if (ab.getMeasurement() != AssetBook.Measurement.REVALUATION) {
                    throw new ApiError(HttpStatus.CONFLICT, "This asset is measured at cost: set it to the revaluation model first.", "COST_MODEL");
                }
                if (in.valuer() == null || in.valuer().isBlank()) throw new ApiError(HttpStatus.BAD_REQUEST, "Name the valuer.", "VALUER_REQUIRED");
                newValue = FinanceRules.money(in.newValue());
                if (newValue == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the revalued amount.", "AMOUNT_INVALID");
                FinanceRules.Revaluation r = FinanceRules.revalue(ab.getNbv(), newValue, ab.getRevaluationSurplus(), ab.getRevaluationExpensed());
                BigDecimal eliminated = ab.getAccumulated().add(ab.getImpairment());
                // accumulated depreciation (and impairment) is eliminated against the cost
                jl.add(JournalWriter.Line.debit(JournalWriter.Role.ACCUMULATED_DEPRECIATION, eliminated, a.id(), a.categoryId(), a.branchId(), ref,
                        "Revaluation: accumulated depreciation eliminated"));
                jl.add(JournalWriter.Line.credit(JournalWriter.Role.ASSET_COST, eliminated, a.id(), a.categoryId(), a.branchId(), ref,
                        "Revaluation: accumulated depreciation eliminated"));
                // the difference: cost up (or down), against the surplus and the income statement
                jl.add(JournalWriter.Line.debit(JournalWriter.Role.ASSET_COST, r.difference(), a.id(), a.categoryId(), a.branchId(), ref, "Revaluation"));
                jl.add(JournalWriter.Line.credit(JournalWriter.Role.REVALUATION_SURPLUS, r.toSurplus(), a.id(), a.categoryId(), a.branchId(), ref,
                        "Revaluation surplus"));
                jl.add(JournalWriter.Line.credit(JournalWriter.Role.IMPAIRMENT_LOSS, r.toIncome(), a.id(), a.categoryId(), a.branchId(), ref,
                        "Revaluation through profit or loss"));
                ab.setCost(newValue);
                ab.setAccumulated(BigDecimal.ZERO);
                ab.setImpairment(BigDecimal.ZERO);
                ab.setNbv(newValue);
                ab.setShadowNbv(newValue);
                ab.setRevaluationSurplus(r.surplusAfter());
                ab.setRevaluationExpensed(r.expensedAfter());
                if (ab.getResidual().compareTo(newValue) > 0) ab.setResidual(newValue);
                if (ab.getStatus() == AssetBook.Status.FULLY_DEPRECIATED && newValue.compareTo(ab.getResidual()) > 0) ab.setStatus(AssetBook.Status.ACTIVE);
                amount = r.difference();
            }
            case IMPAIRMENT -> {
                newValue = FinanceRules.money(in.newValue());
                amount = FinanceRules.impairmentLoss(ab.getNbv(), newValue);
                if (ab.getShadowNbv() == null) ab.setShadowNbv(ab.getNbv());
                ab.setImpairment(ab.getImpairment().add(amount));
                ab.setNbv(ab.getNbv().subtract(amount));
                if (ab.getNbv().compareTo(ab.getResidual()) <= 0 && ab.getMethod() != AssetBook.Method.NONE) {
                    ab.setStatus(AssetBook.Status.FULLY_DEPRECIATED);
                }
                jl.add(JournalWriter.Line.debit(JournalWriter.Role.IMPAIRMENT_LOSS, amount, a.id(), a.categoryId(), a.branchId(), ref, "Impairment"));
                jl.add(JournalWriter.Line.credit(JournalWriter.Role.ACCUMULATED_DEPRECIATION, amount, a.id(), a.categoryId(), a.branchId(), ref,
                        "Impairment"));
            }
            case IMPAIRMENT_REVERSAL -> {
                amount = FinanceRules.reversal(in.amount(), ab.getImpairment(), ab.getNbv(),
                        ab.getShadowNbv() == null ? ab.getNbv().add(ab.getImpairment()) : ab.getShadowNbv());
                ab.setImpairment(ab.getImpairment().subtract(amount));
                ab.setNbv(ab.getNbv().add(amount));
                if (ab.getStatus() == AssetBook.Status.FULLY_DEPRECIATED) ab.setStatus(AssetBook.Status.ACTIVE);
                jl.add(JournalWriter.Line.debit(JournalWriter.Role.ACCUMULATED_DEPRECIATION, amount, a.id(), a.categoryId(), a.branchId(), ref,
                        "Impairment reversed"));
                jl.add(JournalWriter.Line.credit(JournalWriter.Role.IMPAIRMENT_LOSS, amount, a.id(), a.categoryId(), a.branchId(), ref,
                        "Impairment reversed"));
            }
            case ESTIMATE_CHANGE -> {
                boolean any = false;
                if (in.lifeMonths() != null) {
                    if (in.lifeMonths() <= ab.getMonthsCharged()) {
                        throw new ApiError(HttpStatus.BAD_REQUEST, "The life must be longer than the " + ab.getMonthsCharged()
                                + " months already depreciated.", "LIFE_INVALID");
                    }
                    ab.setLifeMonths(FinanceBooks.life(in.lifeMonths()));
                    any = true;
                }
                if (in.residual() != null) {
                    BigDecimal res = FinanceRules.money(in.residual());
                    if (res.compareTo(ab.getNbv()) > 0) {
                        throw new ApiError(HttpStatus.BAD_REQUEST, "The residual value cannot be above the net book value.", "RESIDUAL_INVALID");
                    }
                    ab.setResidual(res);
                    any = true;
                }
                if (in.method() != null) {
                    if (in.method() == AssetBook.Method.POOL) throw new ApiError(HttpStatus.BAD_REQUEST, "Pools are for the tax book.", "METHOD_INVALID");
                    ab.setMethod(in.method());
                    any = true;
                }
                if (in.annualRate() != null) {
                    ab.setAnnualRate(FinanceBooks.rate(in.annualRate()));
                    any = true;
                }
                if (in.totalUnits() != null) {
                    ab.setTotalUnits(in.totalUnits().signum() > 0 ? in.totalUnits() : null);
                    any = true;
                }
                if (!any) throw new ApiError(HttpStatus.BAD_REQUEST, "Change the life, residual, method, rate or units.", "ESTIMATE_REQUIRED");
                // the method must still have what it needs: a life longer than what is charged, a rate, a meter and units
                if (ab.getMethod() == AssetBook.Method.STRAIGHT_LINE
                        && (ab.getLifeMonths() == null || ab.getLifeMonths() <= ab.getMonthsCharged())) {
                    throw new ApiError(HttpStatus.BAD_REQUEST, "Straight line needs a life longer than the " + ab.getMonthsCharged()
                            + " months already depreciated.", "LIFE_INVALID");
                }
                if (ab.getStatus() != AssetBook.Status.INCOMPLETE && FinanceBooks.statusOf(ab, true) == AssetBook.Status.INCOMPLETE) {
                    throw new ApiError(HttpStatus.BAD_REQUEST, "The method needs its rate, or its meter and total units.", "ESTIMATE_INCOMPLETE");
                }
                if (ab.getStatus() == AssetBook.Status.FULLY_DEPRECIATED && ab.getNbv().compareTo(ab.getResidual()) > 0) {
                    ab.setStatus(AssetBook.Status.ACTIVE);
                }
                if (ab.getStatus() == AssetBook.Status.INCOMPLETE) ab.setStatus(FinanceBooks.statusOf(ab, true));
            }
            case OPENING_BALANCE -> throw new IllegalStateException("opening balances come from the import");
        }
        cs.save(ab);
        cs.flush();
        ValueAdjustment v = record(org, a.id(), acc.getId(), ab.getId(), type, amount, newValue, before, snapshot(ab), date, in.valuer(), reason,
                sourceType, sourceId);
        if (!jl.isEmpty()) journal.write(org, type.name(), v.getId(), date, jl);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("adjustmentId", v.getId().toString());
        data.put("type", type.name());
        if (amount != null) data.put("amount", amount);
        if (newValue != null) data.put("newValue", newValue);
        data.put("nbv", ab.getNbv());
        ledger.record(a.id(), AssetEventType.VALUE_ADJUSTED, data);
        return v;
    }

    private ValueAdjustment record(UUID org, UUID asset, UUID book, UUID assetBook, ValueAdjustment.Type type, BigDecimal amount, BigDecimal newValue,
                                   Map<String, Object> before, Map<String, Object> after, LocalDate date, String valuer, String reason,
                                   String sourceType, UUID sourceId) {
        ValueAdjustment v = new ValueAdjustment();
        v.setId(JavaUtils.genId());
        v.setOrganisationId(org);
        v.setAssetId(asset);
        v.setBookId(book);
        v.setAssetBookId(assetBook);
        v.setType(type);
        v.setAmount(amount);
        v.setNewValue(newValue);
        v.setOldValues(JournalWriter.JSON.writeValueAsString(before));
        v.setNewValues(JournalWriter.JSON.writeValueAsString(after));
        v.setEffectiveDate(date);
        v.setValuer(valuer == null || valuer.isBlank() ? null : valuer.trim());
        v.setReason(reason == null ? null : reason.length() > 2000 ? reason.substring(0, 2000) : reason);
        v.setSourceType(sourceType);
        v.setSourceId(sourceId);
        v.setCreatedByMembershipId(com.pointregister.utils.RequestContext.find().map(c -> c.membershipId()).orElse(null));
        cs.save(v);
        cs.flush();
        return v;
    }

    private AssetBook locked(UUID asset, UUID book) {
        AssetBook ab = AssetBook.query(cs.getEm()).where(AssetBook._assetId, asset).andWhere(AssetBook._bookId, book)
                .andWhereIsNull(AssetBook._deletedAt).execute();
        if (ab == null) throw new ApiError(HttpStatus.CONFLICT, "This asset is not on the books (it has left the register).", "ASSET_DISPOSED");
        cs.getEm().refresh(ab, LockModeType.PESSIMISTIC_WRITE);
        return ab;
    }

    private static BigDecimal positive(BigDecimal v) {
        BigDecimal m = FinanceRules.money(v);
        if (m == null || m.signum() <= 0) throw new ApiError(HttpStatus.BAD_REQUEST, "Enter an amount above 0.", "AMOUNT_INVALID");
        return m;
    }

    static Map<String, Object> snapshot(AssetBook ab) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cost", ab.getCost());
        m.put("accumulated", ab.getAccumulated());
        m.put("impairment", ab.getImpairment());
        m.put("nbv", ab.getNbv());
        m.put("residual", ab.getResidual());
        m.put("lifeMonths", ab.getLifeMonths());
        m.put("method", ab.getMethod().name());
        m.put("annualRate", ab.getAnnualRate());
        m.put("revaluationSurplus", ab.getRevaluationSurplus());
        return m;
    }

    static AdjustmentView view(ValueAdjustment v) {
        return new AdjustmentView(v.getId(), v.getAssetId(), v.getBookId(), v.getType(), v.getAmount(), v.getNewValue(),
                JournalWriter.JSON.readTree(v.getOldValues()), JournalWriter.JSON.readTree(v.getNewValues()), v.getEffectiveDate(), v.getValuer(),
                v.getReason(), v.getSourceType(), v.getSourceId(), v.getCreatedByMembershipId(), v.getCreatedAt());
    }
}
