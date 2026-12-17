package com.example.lending.loanapplication.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.time.LocalDate;

public class FirstDueDateWindowValidator
        implements ConstraintValidator<FirstDueDateWindow, LocalDate> {

    @Override
    public boolean isValid(LocalDate value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        LocalDate today = LocalDate.now();
        LocalDate earliest = today.plusDays(1);
        LocalDate latest = today.plusDays(90);
        return !value.isBefore(earliest) && !value.isAfter(latest);
    }
}
