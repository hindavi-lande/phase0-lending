package com.example.lending.loan;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(
        name = "installments",
        uniqueConstraints = {
            @UniqueConstraint(name = "uk_installments_loan_sequence", columnNames = {"loan_id", "sequence"})
        })
public class Installment {

    @Id
    @GeneratedValue
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "loan_id", nullable = false, updatable = false)
    private Loan loan;

    @Column(name = "sequence", nullable = false, updatable = false)
    private int sequence;

    @Column(name = "due_date", nullable = false, updatable = false)
    private LocalDate dueDate;

    @Column(name = "opening_balance", nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal openingBalance;

    @Column(name = "principal", nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal principal;

    @Column(name = "interest", nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal interest;

    @Column(name = "total", nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal total;

    @Column(name = "closing_balance", nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal closingBalance;

    protected Installment() {
        // required by JPA
    }

    public Installment(
            Loan loan,
            int sequence,
            LocalDate dueDate,
            BigDecimal openingBalance,
            BigDecimal principal,
            BigDecimal interest,
            BigDecimal total,
            BigDecimal closingBalance) {
        this.loan = loan;
        this.sequence = sequence;
        this.dueDate = dueDate;
        this.openingBalance = openingBalance.setScale(2, RoundingMode.HALF_UP);
        this.principal = principal.setScale(2, RoundingMode.HALF_UP);
        this.interest = interest.setScale(2, RoundingMode.HALF_UP);
        this.total = total.setScale(2, RoundingMode.HALF_UP);
        this.closingBalance = closingBalance.setScale(2, RoundingMode.HALF_UP);
    }

    public UUID getId() {
        return id;
    }

    public Loan getLoan() {
        return loan;
    }

    public int getSequence() {
        return sequence;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public BigDecimal getOpeningBalance() {
        return openingBalance;
    }

    public BigDecimal getPrincipal() {
        return principal;
    }

    public BigDecimal getInterest() {
        return interest;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public BigDecimal getClosingBalance() {
        return closingBalance;
    }
}
