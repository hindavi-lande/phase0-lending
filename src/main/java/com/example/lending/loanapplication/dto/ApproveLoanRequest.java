package com.example.lending.loanapplication.dto;

import com.example.lending.loanapplication.validation.FirstDueDateWindow;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

public record ApproveLoanRequest(
        @NotBlank(message = "reviewerId is required")
        @Size(max = 100, message = "reviewerId must be at most 100 characters")
        String reviewerId,

        @NotNull(message = "annualInterestRate is required")
        @DecimalMin(value = "0.00", message = "annualInterestRate must be between 0 and 36")
        @DecimalMax(value = "36.00", message = "annualInterestRate must be between 0 and 36")
        @Digits(integer = 2, fraction = 2, message = "annualInterestRate must have at most 2 decimals")
        BigDecimal annualInterestRate,

        @NotNull(message = "firstDueDate is required")
        @FirstDueDateWindow
        LocalDate firstDueDate,

        @Size(max = 200, message = "note must be at most 200 characters")
        String note) {
}
