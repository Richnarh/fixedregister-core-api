package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A month of a book: open, or closed by its posted run. */
@Entity
@Table(name = "period")
public class Period extends OrganisationRecord {
    public enum Status { OPEN, CLOSED }

    public static final String _bookId = "bookId";
    @Column(name = "book_id", nullable = false)
    private UUID bookId;

    public static final String _year = "year";
    @Column(name = "year", nullable = false)
    private int year;

    public static final String _month = "month";
    @Column(name = "month", nullable = false)
    private int month;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.OPEN;

    public static final String _closedAt = "closedAt";
    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    public UUID getBookId() {
        return bookId;
    }

    public void setBookId(UUID bookId) {
        this.bookId = bookId;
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

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(OffsetDateTime closedAt) {
        this.closedAt = closedAt;
    }

    public static QueryBuilder<Period> query(EntityManager em) {
        return new QueryBuilder<>(em, Period.class);
    }
}
