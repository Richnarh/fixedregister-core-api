package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A book's depreciation for one month: drafted, reviewed, posted (or reversed). */
@Entity
@Table(name = "depreciation_run")
public class DepreciationRun extends OrganisationRecord {
    public enum Status { DRAFT, REVIEWED, POSTED, REVERSED }

    public static final String _bookId = "bookId";
    @Column(name = "book_id", nullable = false)
    private UUID bookId;

    public static final String _periodId = "periodId";
    @Column(name = "period_id", nullable = false)
    private UUID periodId;

    public static final String _year = "year";
    @Column(name = "year", nullable = false)
    private int year;

    public static final String _month = "month";
    @Column(name = "month", nullable = false)
    private int month;

    public static final String _number = "number";
    @Column(name = "number", nullable = false)
    private String number;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.DRAFT;

    public static final String _total = "total";
    @Column(name = "total", nullable = false)
    private BigDecimal total = BigDecimal.ZERO;

    public static final String _lineCount = "lineCount";
    @Column(name = "line_count", nullable = false)
    private int lineCount;

    public static final String _preparedByMembershipId = "preparedByMembershipId";
    @Column(name = "prepared_by_membership_id")
    private UUID preparedByMembershipId;

    public static final String _reviewedByMembershipId = "reviewedByMembershipId";
    @Column(name = "reviewed_by_membership_id")
    private UUID reviewedByMembershipId;

    public static final String _postedByMembershipId = "postedByMembershipId";
    @Column(name = "posted_by_membership_id")
    private UUID postedByMembershipId;

    public static final String _preparedAt = "preparedAt";
    @Column(name = "prepared_at")
    private OffsetDateTime preparedAt;

    public static final String _reviewedAt = "reviewedAt";
    @Column(name = "reviewed_at")
    private OffsetDateTime reviewedAt;

    public static final String _postedAt = "postedAt";
    @Column(name = "posted_at")
    private OffsetDateTime postedAt;

    public static final String _reversedAt = "reversedAt";
    @Column(name = "reversed_at")
    private OffsetDateTime reversedAt;

    public static final String _reversalReason = "reversalReason";
    @Column(name = "reversal_reason")
    private String reversalReason;

    public UUID getBookId() {
        return bookId;
    }

    public void setBookId(UUID bookId) {
        this.bookId = bookId;
    }

    public UUID getPeriodId() {
        return periodId;
    }

    public void setPeriodId(UUID periodId) {
        this.periodId = periodId;
    }

    public int getYear() {
        return year;
    }

    public void setYear(int year) {
        this.year = year;
    }

    public int getMonth() {
        return month;
    }

    public void setMonth(int month) {
        this.month = month;
    }

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public void setTotal(BigDecimal total) {
        this.total = total;
    }

    public int getLineCount() {
        return lineCount;
    }

    public void setLineCount(int lineCount) {
        this.lineCount = lineCount;
    }

    public UUID getPreparedByMembershipId() {
        return preparedByMembershipId;
    }

    public void setPreparedByMembershipId(UUID preparedByMembershipId) {
        this.preparedByMembershipId = preparedByMembershipId;
    }

    public UUID getReviewedByMembershipId() {
        return reviewedByMembershipId;
    }

    public void setReviewedByMembershipId(UUID reviewedByMembershipId) {
        this.reviewedByMembershipId = reviewedByMembershipId;
    }

    public UUID getPostedByMembershipId() {
        return postedByMembershipId;
    }

    public void setPostedByMembershipId(UUID postedByMembershipId) {
        this.postedByMembershipId = postedByMembershipId;
    }

    public OffsetDateTime getPreparedAt() {
        return preparedAt;
    }

    public void setPreparedAt(OffsetDateTime preparedAt) {
        this.preparedAt = preparedAt;
    }

    public OffsetDateTime getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(OffsetDateTime reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public OffsetDateTime getPostedAt() {
        return postedAt;
    }

    public void setPostedAt(OffsetDateTime postedAt) {
        this.postedAt = postedAt;
    }

    public OffsetDateTime getReversedAt() {
        return reversedAt;
    }

    public void setReversedAt(OffsetDateTime reversedAt) {
        this.reversedAt = reversedAt;
    }

    public String getReversalReason() {
        return reversalReason;
    }

    public void setReversalReason(String reversalReason) {
        this.reversalReason = reversalReason;
    }

    public static QueryBuilder<DepreciationRun> query(EntityManager em) {
        return new QueryBuilder<>(em, DepreciationRun.class);
    }
}
