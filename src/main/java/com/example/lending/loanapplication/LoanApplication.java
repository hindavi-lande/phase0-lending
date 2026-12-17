package com.example.lending.loanapplication;

import com.example.lending.borrower.Borrower;
import com.example.lending.common.ConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "loan_applications")
public class LoanApplication {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "borrower_id", nullable = false)
    private Borrower borrower;

    @Column(name = "requested_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal requestedAmount;

    @Column(name = "term_months", nullable = false)
    private int termMonths;

    @Column(name = "purpose", nullable = false, length = 200)
    private String purpose;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private LoanApplicationStatus status;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @Column(name = "reviewer_id", length = 100)
    private String reviewerId;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "reason", length = 200)
    private String reason;

    @Column(name = "note", length = 200)
    private String note;

    protected LoanApplication() {
        // required by JPA
    }

    public LoanApplication(
            Borrower borrower,
            BigDecimal requestedAmount,
            int termMonths,
            String purpose,
            LoanApplicationStatus status) {
        this.borrower = borrower;
        this.requestedAmount = requestedAmount;
        this.termMonths = termMonths;
        this.purpose = purpose;
        this.status = status;
        this.submittedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public Borrower getBorrower() {
        return borrower;
    }

    public void setBorrower(Borrower borrower) {
        this.borrower = borrower;
    }

    public BigDecimal getRequestedAmount() {
        return requestedAmount;
    }

    public void setRequestedAmount(BigDecimal requestedAmount) {
        this.requestedAmount = requestedAmount;
    }

    public int getTermMonths() {
        return termMonths;
    }

    public void setTermMonths(int termMonths) {
        this.termMonths = termMonths;
    }

    public String getPurpose() {
        return purpose;
    }

    public void setPurpose(String purpose) {
        this.purpose = purpose;
    }

    public LoanApplicationStatus getStatus() {
        return status;
    }

    public void setStatus(LoanApplicationStatus status) {
        this.status = status;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public String getReviewerId() {
        return reviewerId;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public String getReason() {
        return reason;
    }

    public String getNote() {
        return note;
    }

    public boolean isDecided() {
        return status == LoanApplicationStatus.APPROVED || status == LoanApplicationStatus.REJECTED;
    }

    public void startReview(String reviewerId) {
        if (status != LoanApplicationStatus.SUBMITTED) {
            throw new ConflictException(
                    "Application status cannot change from " + status + " to UNDER_REVIEW");
        }
        this.status = LoanApplicationStatus.UNDER_REVIEW;
        this.reviewerId = reviewerId;
        this.reviewedAt = Instant.now();
    }

    public void approve(String reviewerId, String note) {
        if (status == LoanApplicationStatus.APPROVED) {
            throw new ConflictException("Application has already been decided");
        }
        if (status != LoanApplicationStatus.UNDER_REVIEW) {
            throw new ConflictException(
                    "Application status cannot change from " + status + " to APPROVED");
        }
        this.status = LoanApplicationStatus.APPROVED;
        this.reviewerId = reviewerId;
        this.decidedAt = Instant.now();
        this.note = note;
        this.reason = null;
    }

    public void reject(String reviewerId, String reason) {
        if (status != LoanApplicationStatus.UNDER_REVIEW) {
            throw new ConflictException(
                    "Application status cannot change from " + status + " to REJECTED");
        }
        this.status = LoanApplicationStatus.REJECTED;
        this.reviewerId = reviewerId;
        this.decidedAt = Instant.now();
        this.reason = reason;
        this.note = null;
    }
}
