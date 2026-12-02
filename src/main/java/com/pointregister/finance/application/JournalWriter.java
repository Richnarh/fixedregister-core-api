package com.pointregister.finance.application;

import com.pointregister.factory.CrudService;
import com.pointregister.finance.domain.GlMapping;
import com.pointregister.finance.domain.JournalLine;
import com.pointregister.utils.JavaUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Writes the journal lines a posting makes (runs, additions, revaluations, impairments, disposals) on the accounts the
 * general ledger mapping gives (the category's, else the organisation's default). An account not mapped yet is left
 * empty: the line is kept, and the export refuses until it is mapped. Every journal balances.
 */
@Component
public class JournalWriter {
    static final JsonMapper JSON = JsonMapper.builder().build();

    /** The accounts of the mapping. */
    public enum Role { ASSET_COST, ACCUMULATED_DEPRECIATION, DEPRECIATION_EXPENSE, DISPOSAL_GAIN_LOSS, REVALUATION_SURPLUS, IMPAIRMENT_LOSS,
        PROCEEDS_CLEARING, RETAINED_EARNINGS,
        /** IAS 41: biological assets at fair value less costs to sell, and the gain or loss on that value. */
        BIOLOGICAL_ASSETS, FAIR_VALUE_GAIN_LOSS }

    /** One line: a debit or a credit (one of them 0) on an account role, for an asset of a category at a branch. */
    public record Line(Role role, BigDecimal debit, BigDecimal credit, UUID assetId, UUID categoryId, UUID branchId, String reference,
                       String description) {
        public static Line debit(Role role, BigDecimal amount, UUID asset, UUID category, UUID branch, String reference, String description) {
            return new Line(role, amount, BigDecimal.ZERO, asset, category, branch, reference, description);
        }

        public static Line credit(Role role, BigDecimal amount, UUID asset, UUID category, UUID branch, String reference, String description) {
            return new Line(role, BigDecimal.ZERO, amount, asset, category, branch, reference, description);
        }
    }

    private final CrudService cs;

    public JournalWriter(CrudService cs) {
        this.cs = cs;
    }

    /** Writes a journal; lines of 0 are left out. {@link IllegalStateException} when it does not balance. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void write(UUID org, String sourceType, UUID sourceId, LocalDate date, List<Line> lines) {
        List<Line> kept = lines.stream().filter(l -> l.debit().signum() != 0 || l.credit().signum() != 0).toList();
        BigDecimal dr = kept.stream().map(Line::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cr = kept.stream().map(Line::credit).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (dr.compareTo(cr) != 0) throw new IllegalStateException("Unbalanced journal " + sourceType + " " + sourceId + ": " + dr + " / " + cr);
        Map<UUID, GlMapping> mappings = new HashMap<>();
        GlMapping fallback = mapping(null);
        for (Line l : kept) {
            GlMapping m = l.categoryId() == null ? null : mappings.computeIfAbsent(l.categoryId(), this::mapping);
            String account = account(m, l.role());
            if (account == null) account = account(fallback, l.role());
            String centre = costCentre(m, l.branchId());
            if (centre == null) centre = costCentre(fallback, l.branchId());
            for (boolean debit : new boolean[]{true, false}) {
                BigDecimal amount = debit ? l.debit() : l.credit();
                if (amount.signum() == 0) continue;
                // a negative amount goes to the other side
                boolean side = amount.signum() > 0 == debit;
                JournalLine j = new JournalLine();
                j.setId(JavaUtils.genId());
                j.setOrganisationId(org);
                j.setSourceType(sourceType);
                j.setSourceId(sourceId);
                j.setLineDate(date);
                j.setAccountRole(l.role().name());
                j.setAccount(account);
                j.setDebit(side ? amount.abs() : BigDecimal.ZERO);
                j.setCredit(side ? BigDecimal.ZERO : amount.abs());
                j.setBranchId(l.branchId());
                j.setCostCentre(centre);
                j.setAssetId(l.assetId());
                j.setCategoryId(l.categoryId());
                j.setReference(l.reference());
                j.setDescription(l.description());
                cs.save(j);
            }
        }
        cs.flush();
    }

    /** The category's mapping, or the organisation's default (null category); null when none. */
    GlMapping mapping(UUID categoryId) {
        var q = GlMapping.query(cs.getEm()).whereIsNull(GlMapping._deletedAt);
        if (categoryId == null) q.andWhereIsNull(GlMapping._categoryId);
        else q.andWhere(GlMapping._categoryId, categoryId);
        return q.execute();
    }

    static String account(GlMapping m, Role role) {
        if (m == null) return null;
        String a = switch (role) {
            case ASSET_COST -> m.getAssetCost();
            case ACCUMULATED_DEPRECIATION -> m.getAccumulatedDepreciation();
            case DEPRECIATION_EXPENSE -> m.getDepreciationExpense();
            case DISPOSAL_GAIN_LOSS -> m.getDisposalGainLoss();
            case REVALUATION_SURPLUS -> m.getRevaluationSurplus();
            case IMPAIRMENT_LOSS -> m.getImpairmentLoss();
            case PROCEEDS_CLEARING -> m.getProceedsClearing();
            case RETAINED_EARNINGS -> m.getRetainedEarnings();
            case BIOLOGICAL_ASSETS -> m.getBiologicalAssets();
            case FAIR_VALUE_GAIN_LOSS -> m.getFairValueGainLoss();
        };
        return a == null || a.isBlank() ? null : a;
    }

    static String costCentre(GlMapping m, UUID branchId) {
        if (m == null || branchId == null) return null;
        JsonNode n = JSON.readTree(m.getCostCentreByBranch()).get(branchId.toString());
        return n == null || n.isNull() ? null : n.asString();
    }
}
