package com.quizroyale.quiz_royale.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * Normalizes {@link DataSourceProperties} before HikariCP creates the connection pool so managed
 * PostgreSQL URLs pasted with {@code postgres://}, {@code postgresql://}, or embedded
 * {@code user:password@} authority credentials boot cleanly on cloud hosts such as Render and Neon.
 */
@Configuration
public class DatabaseUrlConfig {

    private static final Logger log = LoggerFactory.getLogger(DatabaseUrlConfig.class);

    @Bean
    public static BeanPostProcessor dataSourceUrlNormalizingPostProcessor(Environment environment) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) throws BeansException {
                if (bean instanceof DataSourceProperties properties) {
                    applyNormalization(properties, environment);
                }
                return bean;
            }
        };
    }

    static void applyNormalization(DataSourceProperties properties, Environment environment) {
        String rawUrl = properties.getUrl();
        if (!StringUtils.hasText(rawUrl)) {
            return;
        }

        PostgresUrlNormalizer.NormalizedJdbcUrl normalized = PostgresUrlNormalizer.normalize(rawUrl);
        if (!rawUrl.equals(normalized.jdbcUrl())) {
            log.info("Normalized datasource URL scheme/authority for JDBC driver compatibility.");
            properties.setUrl(normalized.jdbcUrl());
        }

        if (normalized.username() != null && shouldApplyExtractedCredential(
                properties.getUsername(),
                environment.getProperty("DB_USER"),
                environment.getProperty("SPRING_DATASOURCE_USERNAME"),
                "quizuser"
        )) {
            properties.setUsername(normalized.username());
        }

        if (normalized.password() != null && shouldApplyExtractedCredential(
                properties.getPassword(),
                environment.getProperty("DB_PASSWORD"),
                environment.getProperty("SPRING_DATASOURCE_PASSWORD"),
                "quizpass"
        )) {
            properties.setPassword(normalized.password());
        }
    }

    private static boolean shouldApplyExtractedCredential(
            String currentValue,
            String envOverride,
            String springEnvOverride,
            String prodFallbackPlaceholder
    ) {
        if (!StringUtils.hasText(currentValue)) {
            return true;
        }
        return prodFallbackPlaceholder.equals(currentValue)
                && !StringUtils.hasText(envOverride)
                && !StringUtils.hasText(springEnvOverride);
    }
}
