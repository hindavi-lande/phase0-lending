package com.example.lending.loanapplication.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target({
    ElementType.FIELD,
    ElementType.METHOD,
    ElementType.PARAMETER,
    ElementType.CONSTRUCTOR,
    ElementType.ANNOTATION_TYPE,
    ElementType.TYPE_USE
})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Constraint(validatedBy = FirstDueDateWindowValidator.class)
public @interface FirstDueDateWindow {

    String message() default "firstDueDate must be between 1 and 90 days from today";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
