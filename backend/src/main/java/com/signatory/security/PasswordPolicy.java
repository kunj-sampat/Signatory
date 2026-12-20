package com.signatory.security;

import com.signatory.common.BusinessException;

import java.util.Set;

/**
 * Enterprise password complexity enforcement.
 */
public final class PasswordPolicy {

    private static final Set<String> COMMON_WEAK = Set.of(
            "password1!", "admin123!", "qwerty123!", "changeme1!", "welcome1!", "12345678a!"
    );

    private PasswordPolicy() {}

    public static void validate(String password) {
        if (password == null || password.length() < 8 || password.length() > 128) {
            throw new BusinessException("Password must be between 8 and 128 characters.");
        }
        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        boolean hasSpecial = false;

        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isWhitespace(c)) {
                throw new BusinessException("Password must not contain spaces.");
            }
            if (Character.isUpperCase(c)) hasUpper = true;
            else if (Character.isLowerCase(c)) hasLower = true;
            else if (Character.isDigit(c)) hasDigit = true;
            else hasSpecial = true;
        }

        if (!hasUpper || !hasLower || !hasDigit || !hasSpecial) {
            throw new BusinessException("Password must include uppercase, lowercase, a digit, and a special character.");
        }
        if (COMMON_WEAK.contains(password.toLowerCase())) {
            throw new BusinessException("Password is too common. Please choose a stronger passphrase.");
        }
    }
}
