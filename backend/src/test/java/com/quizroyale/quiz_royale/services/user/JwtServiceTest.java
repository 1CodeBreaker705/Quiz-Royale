package com.quizroyale.quiz_royale.services.user;

import com.quizroyale.quiz_royale.entities.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    private static final String TEST_SECRET = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";

    private JwtService jwtService;
    private User testUser;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService();
        ReflectionTestUtils.setField(jwtService, "secretKey", TEST_SECRET);
        ReflectionTestUtils.setField(jwtService, "jwtExpirationMs", 86_400_000L);

        testUser = new User("ranjan", "ranjan@example.com", "hashedPassword", User.Role.PLAYER);
        testUser.setId(1L);
    }

    @Test
    void generateToken_producesValidTokenContainingUsername() {
        String token = jwtService.generateToken(testUser);

        assertThat(token).isNotBlank();
        assertThat(jwtService.isTokenValid(token)).isTrue();
        assertThat(jwtService.extractUsername(token)).isEqualTo("ranjan");
        assertThat(jwtService.extractUsernameIfValid(token)).isEqualTo("ranjan");
    }

    @Test
    void isTokenValid_returnsFalseWhenTokenIsTampered() {
        String token = jwtService.generateToken(testUser);
        char lastChar = token.charAt(token.length() - 1);
        char flipped = (lastChar == 'a') ? 'b' : 'a';
        String tamperedToken = token.substring(0, token.length() - 1) + flipped;

        assertThat(jwtService.isTokenValid(tamperedToken)).isFalse();
        assertThat(jwtService.extractUsernameIfValid(tamperedToken)).isNull();
    }

    @Test
    void isTokenValid_returnsFalseForMalformedToken() {
        assertThat(jwtService.isTokenValid("not.a.jwt")).isFalse();
        assertThat(jwtService.isTokenValid("")).isFalse();
        assertThat(jwtService.extractUsernameIfValid("not.a.jwt")).isNull();
        assertThat(jwtService.extractUsernameIfValid("")).isNull();
        assertThat(jwtService.extractUsernameIfValid(null)).isNull();
    }

    @Test
    void isTokenValid_returnsFalseWhenTokenIsExpired() {
        ReflectionTestUtils.setField(jwtService, "jwtExpirationMs", -10_000L);
        String expiredToken = jwtService.generateToken(testUser);

        assertThat(jwtService.isTokenValid(expiredToken)).isFalse();
        assertThat(jwtService.extractUsernameIfValid(expiredToken)).isNull();
    }
}
