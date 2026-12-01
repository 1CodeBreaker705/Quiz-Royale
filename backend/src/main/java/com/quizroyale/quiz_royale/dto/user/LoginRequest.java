package com.quizroyale.quiz_royale.dto.user;

import com.quizroyale.quiz_royale.entities.user.User;
import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
        @NotBlank(message = "Username or email is required")
        String usernameOrEmail,

        @NotBlank(message = "Password is required")
        String password,

        User.Role expectedRole
) {
    public LoginRequest(String usernameOrEmail, String password) {
        this(usernameOrEmail, password, null);
    }
}
