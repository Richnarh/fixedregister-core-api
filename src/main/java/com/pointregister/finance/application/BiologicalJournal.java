package com.pointregister.finance.application;

import com.pointregister.biological.application.BiologicalValueListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Biological assets in the journal (IAS 41), in the valuing or recording transaction:
 * <ul>
 *   <li>a valuation's gain: Dr biological assets, Cr fair value gain or loss (a loss the other way round);</li>
 *   <li>a purchase: Dr biological assets, Cr proceeds clearing;</li>
 *   <li>a sale, cull or harvest at a value: Dr proceeds clearing, Cr biological assets.</li>
 * </ul>
 * So the biological assets account moves with the groups' carrying amount after their opening balances (which, as for
 * other assets, are not journalled). The organisation's default mapping gives the accounts (groups have no category);
 * lines without an account wait for the mapping, as every journal line does.
 */
@Component
class BiologicalJournal implements BiologicalValueListener {
    static final String VALUATION = "BIO_VALUATION";
    static final String MOVEMENT = "BIO_MOVEMENT";

    private final JournalWriter journal;

    BiologicalJournal(JournalWriter journal) {
        this.journal = journal;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void valued(Valued v) {
        if (v.gainLoss() == null || v.gainLoss().signum() == 0) return;
        String ref = v.groupCode();
        String what = v.gainLoss().signum() > 0 ? "Fair value gain" : "Fair value loss";
        // a negative amount lands on the other side (JournalWriter), so a loss reverses the pair
        journal.write(v.organisationId(), VALUATION, v.valuationId(), v.valuedOn(), List.of(
                JournalWriter.Line.debit(JournalWriter.Role.BIOLOGICAL_ASSETS, v.gainLoss(), null, null, v.branchId(), ref, what),
                JournalWriter.Line.credit(JournalWriter.Role.FAIR_VALUE_GAIN_LOSS, v.gainLoss(), null, null, v.branchId(), ref, what)));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void moved(Moved m) {
        if (m.amount() == null || m.amount().signum() <= 0) return;
        String ref = m.groupCode();
        String what = m.in() ? "Biological assets bought" : "Biological assets sold (" + m.kind().toLowerCase(java.util.Locale.ROOT) + ")";
        JournalWriter.Role dr = m.in() ? JournalWriter.Role.BIOLOGICAL_ASSETS : JournalWriter.Role.PROCEEDS_CLEARING;
        JournalWriter.Role cr = m.in() ? JournalWriter.Role.PROCEEDS_CLEARING : JournalWriter.Role.BIOLOGICAL_ASSETS;
        journal.write(m.organisationId(), MOVEMENT, m.movementId(), m.movedOn(), List.of(
                JournalWriter.Line.debit(dr, m.amount(), null, null, m.branchId(), ref, what),
                JournalWriter.Line.credit(cr, m.amount(), null, null, m.branchId(), ref, what)));
    }
}
