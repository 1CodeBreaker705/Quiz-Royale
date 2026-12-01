package com.quizroyale.quiz_royale.services.user;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.regex.Pattern;

public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 128;

    public static final String STRONG_PASSWORD_REGEX =
            "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z0-9\\s])\\S{8,128}$";

    public static final String REQUIREMENT_MESSAGE =
            "Password must be 8-128 characters with uppercase, lowercase, a number, a special character, and no spaces";

    private static final Pattern STRONG_PASSWORD_PATTERN = Pattern.compile(STRONG_PASSWORD_REGEX);

    private PasswordPolicy() {}

    public static boolean isStrong(String password) {
        return password != null && STRONG_PASSWORD_PATTERN.matcher(password).matches();
    }

    public static void validateForRegistration(String password, String normalizedUsername) {
        if (!isStrong(password)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, REQUIREMENT_MESSAGE);
        }
        if (normalizedUsername != null && normalizedUsername.length() >= 3) {
            String lowerPass = password.toLowerCase(Locale.ROOT);
            String lowerUser = normalizedUsername.toLowerCase(Locale.ROOT);
            if (lowerPass.contains(lowerUser)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password cannot contain your username");
            }
        }
    }
}
