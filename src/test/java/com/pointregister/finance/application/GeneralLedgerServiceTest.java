package com.pointregister.finance.application;

import com.pointregister.finance.domain.AssetBook;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The journal export's CSV cells and the books' status rule. No Spring, no database. */
class GeneralLedgerServiceTest {

    @Test
    void csvCellsAreQuotedAndFormulasNeutralised() {
        assertThat(GeneralLedgerService.cell(null)).isEmpty();
        assertThat(GeneralLedgerService.cell("1100")).isEqualTo("1100");
        assertThat(GeneralLedgerService.cell("Desks, chairs")).isEqualTo("\"Desks, chairs\"");
        assertThat(GeneralLedgerService.cell("a \"b\"")).isEqualTo("\"a \"\"b\"\"\"");
        // a spreadsheet would run these as formulas
        assertThat(GeneralLedgerService.cell("=1+1")).isEqualTo("'=1+1");
        assertThat(GeneralLedgerService.cell("@SUM(A1)")).isEqualTo("'@SUM(A1)");
    }

    @Test
    void aBookIsIncompleteUntilItCanBeDepreciated() {
        AssetBook b = new AssetBook();
        b.setMethod(AssetBook.Method.STRAIGHT_LINE);
        assertThat(FinanceBooks.statusOf(b, true)).isEqualTo(AssetBook.Status.INCOMPLETE);
        b.setInServiceDate(java.time.LocalDate.parse("2026-03-10"));
        assertThat(FinanceBooks.statusOf(b, true)).isEqualTo(AssetBook.Status.INCOMPLETE);
        b.setLifeMonths(36);
        assertThat(FinanceBooks.statusOf(b, true)).isEqualTo(AssetBook.Status.ACTIVE);
        assertThat(FinanceBooks.statusOf(b, false)).isEqualTo(AssetBook.Status.INCOMPLETE);
        b.setMethod(AssetBook.Method.NONE);
        assertThat(FinanceBooks.statusOf(b, true)).isEqualTo(AssetBook.Status.ACTIVE);
    }
}
