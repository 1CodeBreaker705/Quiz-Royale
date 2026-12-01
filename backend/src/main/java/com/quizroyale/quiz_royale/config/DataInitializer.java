package com.quizroyale.quiz_royale.config;

import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.question.QuestionRepository;
import com.quizroyale.quiz_royale.repositories.user.UserRepository;
import com.quizroyale.quiz_royale.services.question.QuestionImportService;
import com.quizroyale.quiz_royale.services.user.PasswordPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.io.InputStream;

@Configuration
public class DataInitializer {

    @Bean
    public CommandLineRunner seedInitialData(
            UserRepository userRepository,
            QuestionRepository questionRepository,
            QuestionImportService questionImportService,
            PasswordEncoder passwordEncoder,
            @Value("${app.admin.username}") String adminUsername,
            @Value("${app.admin.email}") String adminEmail,
            @Value("${app.admin.password}") String adminPassword,
            @Value("${app.seed.questions:true}") boolean seedQuestions,
            @Value("${app.admin.enforce-strong-password:false}") boolean enforceStrongAdminPassword
    ) {
        return args -> {
            if (enforceStrongAdminPassword && !PasswordPolicy.isStrong(adminPassword)) {
                throw new IllegalStateException(
                        "Weak ADMIN_PASSWORD rejected in production: " + PasswordPolicy.REQUIREMENT_MESSAGE
                );
            }

            if (!userRepository.existsByUsername(adminUsername) && !userRepository.existsByEmail(adminEmail)) {
                User admin = new User(
                        adminUsername,
                        adminEmail,
                        passwordEncoder.encode(adminPassword),
                        User.Role.ADMIN
                );
                userRepository.save(admin);
            }

            if (seedQuestions && questionRepository.count() == 0) {
                ClassPathResource seedResource = new ClassPathResource("data/questions-seed.csv");
                if (seedResource.exists()) {
                    try (InputStream stream = seedResource.getInputStream()) {
                        questionImportService.importFromStream(stream);
                    }
                }
            }
        };
    }
}
