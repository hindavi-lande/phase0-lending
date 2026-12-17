package com.example.lending.loan;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ScheduleEntry(
        int sequence,
        LocalDate dueDate,
        BigDecimal openingBalance,
        BigDecimal principal,
        BigDecimal interest,
        BigDecimal total,
        BigDecimal closingBalance) {
}
