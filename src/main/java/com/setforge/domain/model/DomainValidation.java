package com.setforge.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

final class DomainValidation {
    static final int MAX_NAME_LENGTH = 120;
    static final int MAX_MESSAGE_LENGTH = 255;
    static final BigDecimal MAX_WEIGHT_KG = new BigDecimal("9999.99");

    private DomainValidation() {
    }

    static String requireText(String value, String fieldName, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required.");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(fieldName + " must be at most " + maxLength + " characters.");
        }
        return trimmed;
    }

    static BigDecimal requireWeight(BigDecimal weight, String fieldName) {
        Objects.requireNonNull(weight, fieldName + " is required.");
        // Check bounds before scaling so values like -0.001 or 10000.00 fail fast.
        if (weight.compareTo(BigDecimal.ZERO) < 0 || weight.compareTo(MAX_WEIGHT_KG) > 0) {
            throw new IllegalArgumentException(fieldName + " must be between 0 and " + MAX_WEIGHT_KG + " kg.");
        }
        return weight.setScale(2, RoundingMode.HALF_UP);
    }

    static int requirePositive(int value, String fieldName) {
        if (value <= 0) {
            throw new IllegalArgumentException(fieldName + " must be at least 1.");
        }
        return value;
    }

    static int requireNonNegative(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + " cannot be negative.");
        }
        return value;
    }
}