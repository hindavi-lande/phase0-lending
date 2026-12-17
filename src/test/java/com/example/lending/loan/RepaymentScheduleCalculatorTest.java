package com.example.lending.loan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class RepaymentScheduleCalculatorTest {

    private final RepaymentScheduleCalculator calculator = new RepaymentScheduleCalculator();

    @Test
    void reducingBalanceExampleMatchesTicketExample() {
        RepaymentSchedule schedule = calculator.calculate(
                new BigDecimal("25000.00"),
                new BigDecimal("12.50"),
                24,
                LocalDate.of(2027, 1, 5));

        assertEquals(new BigDecimal("1182.68"), schedule.monthlyInstalment());
        assertEquals(new BigDecimal("28384.37"), schedule.totalPayable());
        assertEquals(new BigDecimal("3384.37"), schedule.totalInterest());
        assertEquals(LocalDate.of(2027, 1, 5), schedule.firstDueDate());
        assertEquals(LocalDate.of(2028, 12, 5), schedule.maturityDate());
        assertEquals(24, schedule.entries().size());

        ScheduleEntry first = schedule.entries().get(0);
        assertEquals(1, first.sequence());
        assertEquals(LocalDate.of(2027, 1, 5), first.dueDate());
        assertEquals(new BigDecimal("25000.00"), first.openingBalance());
        assertEquals(new BigDecimal("922.26"), first.principal());
        assertEquals(new BigDecimal("260.42"), first.interest());
        assertEquals(new BigDecimal("1182.68"), first.total());
        assertEquals(new BigDecimal("24077.74"), first.closingBalance());

        ScheduleEntry last = schedule.entries().get(23);
        assertEquals(24, last.sequence());
        assertEquals(LocalDate.of(2028, 12, 5), last.dueDate());
        assertEquals(new BigDecimal("1170.54"), last.openingBalance());
        assertEquals(new BigDecimal("1170.54"), last.principal());
        assertEquals(new BigDecimal("12.19"), last.interest());
        assertEquals(new BigDecimal("1182.73"), last.total());
        assertEquals(new BigDecimal("0.00"), last.closingBalance());
    }

    @Test
    void zeroRateDividesPrincipalByTermRoundedHalfUp() {
        RepaymentSchedule schedule = calculator.calculate(
                new BigDecimal("1000.00"),
                new BigDecimal("0.00"),
                3,
                LocalDate.of(2027, 3, 15));

        assertEquals(new BigDecimal("333.33"), schedule.monthlyInstalment());
        assertEquals(new BigDecimal("1000.00"), schedule.totalPayable());
        assertEquals(new BigDecimal("0.00"), schedule.totalInterest());
        assertEquals(3, schedule.entries().size());
        assertEquals(LocalDate.of(2027, 5, 15), schedule.maturityDate());

        ScheduleEntry first = schedule.entries().get(0);
        assertEquals(new BigDecimal("333.33"), first.principal());
        assertEquals(new BigDecimal("0.00"), first.interest());
        assertEquals(new BigDecimal("333.33"), first.total());
        assertEquals(new BigDecimal("666.67"), first.closingBalance());

        ScheduleEntry last = schedule.entries().get(2);
        assertEquals(new BigDecimal("333.34"), last.principal());
        assertEquals(new BigDecimal("0.00"), last.interest());
        assertEquals(new BigDecimal("333.34"), last.total());
        assertEquals(new BigDecimal("0.00"), last.closingBalance());
    }

    @Test
    void roundingAdjustmentMakesFinalRowAbsorbRemainingBalance() {
        BigDecimal principal = new BigDecimal("10000.00");
        RepaymentSchedule schedule = calculator.calculate(
                principal, new BigDecimal("12.00"), 12, LocalDate.of(2027, 1, 1));

        List<ScheduleEntry> entries = schedule.entries();
        assertEquals(12, entries.size());

        for (int i = 0; i < entries.size() - 1; i++) {
            ScheduleEntry entry = entries.get(i);
            assertEquals(
                    schedule.monthlyInstalment().subtract(entry.interest()),
                    entry.principal());
        }

        ScheduleEntry last = entries.get(entries.size() - 1);
        assertEquals(last.openingBalance(), last.principal());
        assertEquals(new BigDecimal("0.00"), last.closingBalance());

        BigDecimal principalSum = entries.stream()
                .map(ScheduleEntry::principal)
                .reduce(new BigDecimal("0.00"), BigDecimal::add);
        assertEquals(0, principal.compareTo(principalSum));
    }

    @Test
    void totalsAreDerivedFromScheduleRows() {
        BigDecimal principal = new BigDecimal("25000.00");
        RepaymentSchedule schedule = calculator.calculate(
                principal, new BigDecimal("12.50"), 24, LocalDate.of(2027, 1, 5));

        BigDecimal sumOfTotals = schedule.entries().stream()
                .map(ScheduleEntry::total)
                .reduce(new BigDecimal("0.00"), BigDecimal::add);
        BigDecimal sumOfPrincipal = schedule.entries().stream()
                .map(ScheduleEntry::principal)
                .reduce(new BigDecimal("0.00"), BigDecimal::add);

        assertEquals(0, schedule.totalPayable().compareTo(sumOfTotals));
        assertEquals(0, schedule.totalInterest().compareTo(sumOfTotals.subtract(principal)));
        assertEquals(0, principal.compareTo(sumOfPrincipal));
    }

    @Test
    void scheduleHasSequentialRowsAndNeverNegativeClosingBalances() {
        RepaymentSchedule schedule = calculator.calculate(
                new BigDecimal("5000.00"),
                new BigDecimal("7.25"),
                36,
                LocalDate.of(2027, 6, 30));

        assertEquals(36, schedule.entries().size());
        for (int i = 0; i < schedule.entries().size(); i++) {
            ScheduleEntry entry = schedule.entries().get(i);
            assertEquals(i + 1, entry.sequence());
            assertTrue(entry.closingBalance().signum() >= 0);
            assertTrue(entry.principal().signum() >= 0);
            assertEquals(
                    entry.openingBalance().subtract(entry.principal()),
                    entry.closingBalance());
            assertEquals(entry.principal().add(entry.interest()), entry.total());
        }
        assertEquals(
                schedule.entries().get(35).dueDate(),
                schedule.maturityDate());
    }

    @Test
    void monthEndDueDatesClampAndReturnToMonthEnd() {
        RepaymentSchedule schedule = calculator.calculate(
                new BigDecimal("1200.00"),
                new BigDecimal("0.00"),
                3,
                LocalDate.of(2027, 1, 31));

        assertEquals(LocalDate.of(2027, 1, 31), schedule.entries().get(0).dueDate());
        assertEquals(LocalDate.of(2027, 2, 28), schedule.entries().get(1).dueDate());
        assertEquals(LocalDate.of(2027, 3, 31), schedule.entries().get(2).dueDate());
        assertEquals(LocalDate.of(2027, 3, 31), schedule.maturityDate());
    }

    @Test
    void leapYearMonthEndDueDatesClampToTwentyNinth() {
        RepaymentSchedule schedule = calculator.calculate(
                new BigDecimal("1200.00"),
                new BigDecimal("0.00"),
                3,
                LocalDate.of(2028, 1, 31));

        assertEquals(LocalDate.of(2028, 1, 31), schedule.entries().get(0).dueDate());
        assertEquals(LocalDate.of(2028, 2, 29), schedule.entries().get(1).dueDate());
        assertEquals(LocalDate.of(2028, 3, 31), schedule.entries().get(2).dueDate());
        assertEquals(LocalDate.of(2028, 3, 31), schedule.maturityDate());
    }

    @Test
    void allMoneyValuesUseScaleTwoHalfUp() {
        RepaymentSchedule schedule = calculator.calculate(
                new BigDecimal("12345.67"),
                new BigDecimal("9.99"),
                17,
                LocalDate.of(2027, 4, 30));

        assertEquals(2, schedule.monthlyInstalment().scale());
        assertEquals(2, schedule.totalPayable().scale());
        assertEquals(2, schedule.totalInterest().scale());
        for (ScheduleEntry entry : schedule.entries()) {
            assertEquals(2, entry.openingBalance().scale());
            assertEquals(2, entry.principal().scale());
            assertEquals(2, entry.interest().scale());
            assertEquals(2, entry.total().scale());
            assertEquals(2, entry.closingBalance().scale());
        }
        assertFalse(schedule.entries().isEmpty());
        assertEquals(
                new BigDecimal("12345.67"),
                schedule.entries().stream()
                        .map(ScheduleEntry::principal)
                        .reduce(new BigDecimal("0.00"), BigDecimal::add)
                        .setScale(2, RoundingMode.HALF_UP));
    }
}
