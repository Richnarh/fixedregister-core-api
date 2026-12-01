package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A numbered export of journal lines (each line is exported once). */
@Entity
@Table(name = "journal_export")
public class JournalExport extends OrganisationRecord {
    public static final String _number = "number";
    @Column(name = "number", nullable = false)
    private String number;

    public static final String _periodFrom = "periodFrom";
    @Column(name = "period_from", nullable = false)
    private LocalDate periodFrom;

    public static final String _periodTo = "periodTo";
    @Column(name = "period_to", nullable = false)
    private LocalDate periodTo;

    public static final String _format = "format";
    @Column(name = "format", nullable = false)
    private String format = "CSV";

    public static final String _fileKey = "fileKey";
    @Column(name = "file_key")
    private String fileKey;

    public static final String _lineCount = "lineCount";
    @Column(name = "line_count", nullable = false)
    private int lineCount;

    public static final String _totalDebit = "totalDebit";
    @Column(name = "total_debit", nullable = false)
    private BigDecimal totalDebit = BigDecimal.ZERO;

    public static final String _exportedByMembershipId = "exportedByMembershipId";
    @Column(name = "exported_by_membership_id")
    private UUID exportedByMembershipId;

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public LocalDate getPeriodFrom() {
        return periodFrom;
    }

    public void setPeriodFrom(LocalDate periodFrom) {
        this.periodFrom = periodFrom;
    }

    public LocalDate getPeriodTo() {
        return periodTo;
    }

    public void setPeriodTo(LocalDate periodTo) {
        this.periodTo = periodTo;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String getFileKey() {
        return fileKey;
    }

    public void setFileKey(String fileKey) {
        this.fileKey = fileKey;
    }

    public int getLineCount() {
        return lineCount;
    }

    public void setLineCount(int lineCount) {
        this.lineCount = lineCount;
    }

    public BigDecimal getTotalDebit() {
        return totalDebit;
    }

    public void setTotalDebit(BigDecimal totalDebit) {
        this.totalDebit = totalDebit;
    }

    public UUID getExportedByMembershipId() {
        return exportedByMembershipId;
    }

    public void setExportedByMembershipId(UUID exportedByMembershipId) {
        this.exportedByMembershipId = exportedByMembershipId;
    }

    public static QueryBuilder<JournalExport> query(EntityManager em) {
        return new QueryBuilder<>(em, JournalExport.class);
    }
}
