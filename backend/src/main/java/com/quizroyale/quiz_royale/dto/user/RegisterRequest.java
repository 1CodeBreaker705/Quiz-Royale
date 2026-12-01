package com.quizroyale.quiz_royale.dto.user;

import com.quizroyale.quiz_royale.services.user.PasswordPolicy;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "Username is required")
        @Size(min = 3, max = 50, message = "Username must be between 3 and 50 characters")
        String username,

        @NotBlank(message = "Email is required")
        @Email(message = "Must be a valid email address")
        String email,

        @NotBlank(message = "Password is required")
        @Pattern(regexp = PasswordPolicy.STRONG_PASSWORD_REGEX, message = PasswordPolicy.REQUIREMENT_MESSAGE)
        String password
) {}
