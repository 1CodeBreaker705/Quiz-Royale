package com.quizroyale.quiz_royale.config;

import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.question.QuestionRepository;
import com.quizroyale.quiz_royale.repositories.user.UserRepository;
import com.quizroyale.quiz_royale.services.question.QuestionImportService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DataInitializerTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private QuestionRepository questionRepository;

    @Mock
    private QuestionImportService questionImportService;

    @Mock
    private PasswordEncoder passwordEncoder;

    private final DataInitializer dataInitializer = new DataInitializer();

    @Test
    void seedInitialData_createsAdminAndImportsQuestionsWhenSeedEnabledAndEmpty() throws Exception {
        when(userRepository.existsByUsername("admin")).thenReturn(false);
        when(userRepository.existsByEmail("admin@quizroyale.com")).thenReturn(false);
        when(passwordEncoder.encode("admin123")).thenReturn("hashed-admin123");
        when(questionRepository.count()).thenReturn(0L);

        CommandLineRunner runner = dataInitializer.seedInitialData(
                userRepository, questionRepository, questionImportService, passwordEncoder,
                "admin", "admin@quizroyale.com", "admin123", true, false
        );
        runner.run();

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("admin");
        assertThat(captor.getValue().getEmail()).isEqualTo("admin@quizroyale.com");
        assertThat(captor.getValue().getPassword()).isEqualTo("hashed-admin123");
        assertThat(captor.getValue().getRole()).isEqualTo(User.Role.ADMIN);

        verify(questionImportService).importFromStream(any(InputStream.class));
    }

    @Test
    void seedInitialData_skipsQuestionCsvImportWhenSeedDisabledInProduction() throws Exception {
        when(userRepository.existsByUsername("lead_admin")).thenReturn(false);
        when(userRepository.existsByEmail("lead@quizroyale.com")).thenReturn(false);
        when(passwordEncoder.encode("StrongPass!99")).thenReturn("hashed-strong");

        CommandLineRunner runner = dataInitializer.seedInitialData(
                userRepository, questionRepository, questionImportService, passwordEncoder,
                "lead_admin", "lead@quizroyale.com", "StrongPass!99", false, true
        );
        runner.run();

        verify(userRepository).save(any(User.class));
        verify(questionRepository, never()).count();
        verify(questionImportService, never()).importFromStream(any(InputStream.class));
    }

    @Test
    void seedInitialData_skipsCreatingSecondAdminIfEmailAlreadyExists() throws Exception {
        when(userRepository.existsByUsername("admin2")).thenReturn(false);
        when(userRepository.existsByEmail("admin@quizroyale.com")).thenReturn(true);

        CommandLineRunner runner = dataInitializer.seedInitialData(
                userRepository, questionRepository, questionImportService, passwordEncoder,
                "admin2", "admin@quizroyale.com", "SecondPass!99", false, true
        );
        runner.run();

        verify(userRepository, never()).save(any(User.class));
        verify(questionImportService, never()).importFromStream(any(InputStream.class));
    }

    @Test
    void seedInitialData_rejectsWeakAdminPasswordWhenEnforcedInProduction() {
        CommandLineRunner runner = dataInitializer.seedInitialData(
                userRepository, questionRepository, questionImportService, passwordEncoder,
                "admin", "admin@quizroyale.com", "admin123", false, true
        );

        assertThatThrownBy(runner::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Weak ADMIN_PASSWORD rejected in production");

        verify(userRepository, never()).save(any(User.class));
    }
}
