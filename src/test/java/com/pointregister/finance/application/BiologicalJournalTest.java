package com.pointregister.finance.application;

import com.pointregister.biological.application.BiologicalValueListener;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BiologicalJournalTest {
    private static final UUID ORG = UUID.randomUUID();
    private static final UUID GROUP = UUID.randomUUID();
    private static final UUID BRANCH = UUID.randomUUID();
    private static final LocalDate DAY = LocalDate.of(2026, 12, 2);

    @SuppressWarnings("unchecked")
    private static List<JournalWriter.Line> written(JournalWriter journal, String source) {
        ArgumentCaptor<List<JournalWriter.Line>> lines = ArgumentCaptor.forClass(List.class);
        verify(journal).write(eq(ORG), eq(source), any(), eq(DAY), lines.capture());
        return lines.getValue();
    }

    @Test
    void aGainDebitsTheAssetsAndCreditsTheGainALossTheOtherWayRound() {
        JournalWriter journal = mock(JournalWriter.class);
        new BiologicalJournal(journal).valued(new BiologicalValueListener.Valued(ORG, GROUP, "FLOCK-A", BRANCH, UUID.randomUUID(), DAY,
                new BigDecimal("81073.00"), new BigDecimal("90000.00"), new BigDecimal("-1927.00")));
        List<JournalWriter.Line> lines = written(journal, BiologicalJournal.VALUATION);
        assertThat(lines).extracting(JournalWriter.Line::role)
                .containsExactly(JournalWriter.Role.BIOLOGICAL_ASSETS, JournalWriter.Role.FAIR_VALUE_GAIN_LOSS);
        // the writer moves a negative debit to the credit side: the loss credits the assets
        assertThat(lines.get(0).debit()).isEqualByComparingTo("-1927.00");
        assertThat(lines.get(1).credit()).isEqualByComparingTo("-1927.00");
        assertThat(lines).allMatch(l -> BRANCH.equals(l.branchId()) && "FLOCK-A".equals(l.reference()));
    }

    @Test
    void purchasesAndSalesGoAgainstTheProceedsClearing() {
        JournalWriter bought = mock(JournalWriter.class);
        new BiologicalJournal(bought).moved(new BiologicalValueListener.Moved(ORG, GROUP, "FLOCK-B", BRANCH, UUID.randomUUID(), "PURCHASE", DAY,
                new BigDecimal("16000.00"), true));
        List<JournalWriter.Line> in = written(bought, BiologicalJournal.MOVEMENT);
        assertThat(in.get(0).role()).isEqualTo(JournalWriter.Role.BIOLOGICAL_ASSETS);
        assertThat(in.get(0).debit()).isEqualByComparingTo("16000.00");
        assertThat(in.get(1).role()).isEqualTo(JournalWriter.Role.PROCEEDS_CLEARING);

        JournalWriter sold = mock(JournalWriter.class);
        new BiologicalJournal(sold).moved(new BiologicalValueListener.Moved(ORG, GROUP, "FLOCK-A", BRANCH, UUID.randomUUID(), "SALE", DAY,
                new BigDecimal("7000.00"), false));
        List<JournalWriter.Line> out = written(sold, BiologicalJournal.MOVEMENT);
        assertThat(out.get(0).role()).isEqualTo(JournalWriter.Role.PROCEEDS_CLEARING);
        assertThat(out.get(1).role()).isEqualTo(JournalWriter.Role.BIOLOGICAL_ASSETS);
        assertThat(out.get(1).credit()).isEqualByComparingTo("7000.00");
    }

    @Test
    void nothingIsWrittenForNoChange() {
        JournalWriter journal = mock(JournalWriter.class);
        BiologicalJournal j = new BiologicalJournal(journal);
        j.valued(new BiologicalValueListener.Valued(ORG, GROUP, "X", BRANCH, UUID.randomUUID(), DAY, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO));
        j.moved(new BiologicalValueListener.Moved(ORG, GROUP, "X", BRANCH, UUID.randomUUID(), "SALE", DAY, BigDecimal.ZERO, false));
        verifyNoInteractions(journal);
    }
}
