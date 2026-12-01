package com.quizroyale.quiz_royale.services.user;

import com.quizroyale.quiz_royale.dto.user.AuthResponse;
import com.quizroyale.quiz_royale.dto.user.LoginRequest;
import com.quizroyale.quiz_royale.dto.user.RegisterRequest;
import com.quizroyale.quiz_royale.dto.user.UserResponse;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @InjectMocks
    private UserService userService;

    private User existingUser;

    @BeforeEach
    void setUp() {
        existingUser = new User("ranjan", "ranjan@example.com", "encoded-pass", User.Role.PLAYER);
        existingUser.setId(1L);
    }

    @Test
    void register_hashesPasswordSavesPlayerAndReturnsToken() {
        RegisterRequest request = new RegisterRequest("ranjan", "ranjan@example.com", "Secret@123");

        when(userRepository.existsByEmail("ranjan@example.com")).thenReturn(false);
        when(userRepository.existsByUsername("ranjan")).thenReturn(false);
        when(passwordEncoder.encode("Secret@123")).thenReturn("encoded-pass");
        when(userRepository.save(any(User.class))).thenReturn(existingUser);
        when(jwtService.generateToken(existingUser)).thenReturn("mock-jwt-token");

        AuthResponse response = userService.register(request);

        assertThat(response.token()).isEqualTo("mock-jwt-token");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.user().username()).isEqualTo("ranjan");
        assertThat(response.user().email()).isEqualTo("ranjan@example.com");
        assertThat(response.user().role()).isEqualTo("PLAYER");
        verify(passwordEncoder).encode("Secret@123");
        verify(userRepository).save(any(User.class));
    }

    @Test
    void register_trimsUsernameAndLowercasesEmail() {
        RegisterRequest request = new RegisterRequest("  ranjan  ", "  RANJAN@Example.com  ", "Secret@123");

        when(userRepository.existsByEmail("ranjan@example.com")).thenReturn(false);
        when(userRepository.existsByUsername("ranjan")).thenReturn(false);
        when(passwordEncoder.encode("Secret@123")).thenReturn("encoded-pass");
        when(userRepository.save(any(User.class))).thenReturn(existingUser);
        when(jwtService.generateToken(existingUser)).thenReturn("mock-jwt-token");

        AuthResponse response = userService.register(request);

        assertThat(response.user().username()).isEqualTo("ranjan");
        verify(userRepository).existsByEmail("ranjan@example.com");
        verify(userRepository).existsByUsername("ranjan");
    }

    @Test
    void register_throwsWhenEmailAlreadyExists() {
        RegisterRequest request = new RegisterRequest("ranjan", "ranjan@example.com", "Secret@123");
        when(userRepository.existsByEmail("ranjan@example.com")).thenReturn(true);

        assertThatThrownBy(() -> userService.register(request))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(rse.getReason()).isEqualTo("Email already in use");
                });

        verify(userRepository, never()).save(any());
    }

    @Test
    void register_throwsWhenUsernameAlreadyTaken() {
        RegisterRequest request = new RegisterRequest("ranjan", "ranjan@example.com", "Secret@123");
        when(userRepository.existsByEmail("ranjan@example.com")).thenReturn(false);
        when(userRepository.existsByUsername("ranjan")).thenReturn(true);

        assertThatThrownBy(() -> userService.register(request))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(rse.getReason()).isEqualTo("Username already taken");
                });

        verify(userRepository, never()).save(any());
    }

    @Test
    void register_rejectsWeakPasswordAndPasswordContainingUsername() {
        RegisterRequest weak = new RegisterRequest("ranjan", "ranjan@example.com", "password123");
        assertThatThrownBy(() -> userService.register(weak))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        RegisterRequest containsUser = new RegisterRequest("ranjan", "ranjan@example.com", "Ranjan@2026");
        assertThatThrownBy(() -> userService.register(containsUser))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).contains("username");
                });

        verify(userRepository, never()).save(any());
    }

    @Test
    void login_succeedsWithUsername() {
        LoginRequest request = new LoginRequest("ranjan", "secret123");
        when(userRepository.findByUsernameOrEmail("ranjan", "ranjan")).thenReturn(Optional.of(existingUser));
        when(passwordEncoder.matches("secret123", "encoded-pass")).thenReturn(true);
        when(jwtService.generateToken(existingUser)).thenReturn("mock-jwt-token");

        AuthResponse response = userService.login(request);

        assertThat(response.token()).isEqualTo("mock-jwt-token");
        assertThat(response.user().username()).isEqualTo("ranjan");
    }

    @Test
    void login_succeedsWithEmailFallback() {
        LoginRequest request = new LoginRequest("ranjan@example.com", "secret123");
        when(userRepository.findByUsernameOrEmail("ranjan@example.com", "ranjan@example.com"))
                .thenReturn(Optional.of(existingUser));
        when(passwordEncoder.matches("secret123", "encoded-pass")).thenReturn(true);
        when(jwtService.generateToken(existingUser)).thenReturn("mock-jwt-token");

        AuthResponse response = userService.login(request);

        assertThat(response.token()).isEqualTo("mock-jwt-token");
        assertThat(response.user().email()).isEqualTo("ranjan@example.com");
    }

    @Test
    void login_throwsWhenPasswordDoesNotMatch() {
        LoginRequest request = new LoginRequest("ranjan", "wrongpass");
        when(userRepository.findByUsernameOrEmail("ranjan", "ranjan")).thenReturn(Optional.of(existingUser));
        when(passwordEncoder.matches("wrongpass", "encoded-pass")).thenReturn(false);

        assertThatThrownBy(() -> userService.login(request))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(rse.getReason()).isEqualTo("Invalid username or password");
                });
    }

    @Test
    void login_rejectsPlayerWhenAdminRoleIsExpected() {
        LoginRequest request = new LoginRequest("ranjan", "secret123", User.Role.ADMIN);
        when(userRepository.findByUsernameOrEmail("ranjan", "ranjan")).thenReturn(Optional.of(existingUser));
        when(passwordEncoder.matches("secret123", "encoded-pass")).thenReturn(true);

        assertThatThrownBy(() -> userService.login(request))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(rse.getReason()).isEqualTo("Admin privileges required for Admin Login");
                });

        verify(jwtService, never()).generateToken(any());
    }

    @Test
    void login_rejectsAdminWhenPlayerRoleIsExpected() {
        User adminUser = new User("admin", "admin@quizroyale.com", "encoded-admin", User.Role.ADMIN);
        LoginRequest request = new LoginRequest("admin", "adminpass", User.Role.PLAYER);
        when(userRepository.findByUsernameOrEmail("admin", "admin")).thenReturn(Optional.of(adminUser));
        when(passwordEncoder.matches("adminpass", "encoded-admin")).thenReturn(true);

        assertThatThrownBy(() -> userService.login(request))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(rse.getReason()).isEqualTo("Admin accounts must sign in using the Admin Login tab");
                });

        verify(jwtService, never()).generateToken(any());
    }

    @Test
    void login_succeedsWhenExpectedRoleMatches() {
        User adminUser = new User("admin", "admin@quizroyale.com", "encoded-admin", User.Role.ADMIN);
        LoginRequest request = new LoginRequest("admin", "adminpass", User.Role.ADMIN);
        when(userRepository.findByUsernameOrEmail("admin", "admin")).thenReturn(Optional.of(adminUser));
        when(passwordEncoder.matches("adminpass", "encoded-admin")).thenReturn(true);
        when(jwtService.generateToken(adminUser)).thenReturn("admin-jwt");

        AuthResponse response = userService.login(request);

        assertThat(response.token()).isEqualTo("admin-jwt");
        assertThat(response.user().role()).isEqualTo("ADMIN");
    }

    @Test
    void getAllUsers_mapsEntitiesToUserResponses() {
        when(userRepository.findAll()).thenReturn(List.of(existingUser));

        List<UserResponse> users = userService.getAllUsers();

        assertThat(users).hasSize(1);
        assertThat(users.get(0).username()).isEqualTo("ranjan");
    }

    @Test
    void getUserById_throwsWhenNotFound() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getUserById(99L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(rse.getReason()).isEqualTo("User not found with id: 99");
                });
    }
}
