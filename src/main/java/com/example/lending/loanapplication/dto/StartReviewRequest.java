package com.example.lending.loanapplication.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StartReviewRequest(
        @NotBlank(message = "reviewerId is required")
        @Size(max = 100, message = "reviewerId must be at most 100 characters")
        String reviewerId) {
}
