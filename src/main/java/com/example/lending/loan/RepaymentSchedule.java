package com.example.lending.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record RepaymentSchedule(
        BigDecimal monthlyInstalment,
        BigDecimal totalPayable,
        BigDecimal totalInterest,
        LocalDate firstDueDate,
        LocalDate maturityDate,
        List<ScheduleEntry> entries) {

    public RepaymentSchedule {
        entries = List.copyOf(entries);
    }
}
