package com.example.lending.loan;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Pure reducing-balance repayment schedule calculator. It has no persistence dependencies so it
 * can be unit tested in isolation.
 */
@Component
public class RepaymentScheduleCalculator {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);
    private static final BigDecimal MONTHS_PER_YEAR = BigDecimal.valueOf(12);
    private static final BigDecimal ZERO_MONEY = new BigDecimal("0.00");

    public RepaymentSchedule calculate(
            BigDecimal principal,
            BigDecimal annualInterestRate,
            int termMonths,
            LocalDate firstDueDate) {
        if (principal == null || principal.signum() <= 0) {
            throw new IllegalArgumentException("principal must be greater than zero");
        }
        if (annualInterestRate == null || annualInterestRate.signum() < 0) {
            throw new IllegalArgumentException("annualInterestRate must not be negative");
        }
        if (termMonths < 1) {
            throw new IllegalArgumentException("termMonths must be at least 1");
        }
        if (firstDueDate == null) {
            throw new IllegalArgumentException("firstDueDate is required");
        }

        BigDecimal approvedPrincipal = principal.setScale(2, RoundingMode.HALF_UP);
        BigDecimal monthlyRate = annualInterestRate.divide(PERCENT, MC).divide(MONTHS_PER_YEAR, MC);
        BigDecimal monthlyInstalment =
                computeMonthlyInstalment(approvedPrincipal, monthlyRate, termMonths);

        List<ScheduleEntry> entries = new ArrayList<>(termMonths);
        BigDecimal openingBalance = approvedPrincipal;
        BigDecimal totalPayable = ZERO_MONEY;

        for (int sequence = 1; sequence <= termMonths; sequence++) {
            LocalDate dueDate = firstDueDate.plusMonths(sequence - 1L);
            BigDecimal interest = openingBalance
                    .multiply(monthlyRate, MC)
                    .setScale(2, RoundingMode.HALF_UP);

            BigDecimal principalPortion;
            if (sequence == termMonths) {
                principalPortion = openingBalance;
            } else {
                principalPortion = monthlyInstalment.subtract(interest);
                if (principalPortion.compareTo(openingBalance) > 0) {
                    principalPortion = openingBalance;
                }
            }

            BigDecimal closingBalance = openingBalance.subtract(principalPortion);
            if (closingBalance.signum() < 0) {
                closingBalance = ZERO_MONEY;
            }
            BigDecimal total = principalPortion.add(interest);

            entries.add(new ScheduleEntry(
                    sequence,
                    dueDate,
                    openingBalance.setScale(2, RoundingMode.HALF_UP),
                    principalPortion.setScale(2, RoundingMode.HALF_UP),
                    interest,
                    total.setScale(2, RoundingMode.HALF_UP),
                    closingBalance.setScale(2, RoundingMode.HALF_UP)));

            totalPayable = totalPayable.add(total);
            openingBalance = closingBalance;
        }

        BigDecimal totalInterest = totalPayable.subtract(approvedPrincipal);
        LocalDate maturityDate = firstDueDate.plusMonths(termMonths - 1L);

        return new RepaymentSchedule(
                monthlyInstalment,
                totalPayable.setScale(2, RoundingMode.HALF_UP),
                totalInterest.setScale(2, RoundingMode.HALF_UP),
                firstDueDate,
                maturityDate,
                entries);
    }

    private BigDecimal computeMonthlyInstalment(
            BigDecimal principal, BigDecimal monthlyRate, int termMonths) {
        if (monthlyRate.signum() == 0) {
            return principal.divide(BigDecimal.valueOf(termMonths), 2, RoundingMode.HALF_UP);
        }

        BigDecimal onePlusRate = BigDecimal.ONE.add(monthlyRate);
        BigDecimal growth = onePlusRate.pow(termMonths, MC);
        BigDecimal numerator = principal.multiply(monthlyRate, MC).multiply(growth, MC);
        BigDecimal denominator = growth.subtract(BigDecimal.ONE, MC);

        return numerator.divide(denominator, 2, RoundingMode.HALF_UP);
    }
}
