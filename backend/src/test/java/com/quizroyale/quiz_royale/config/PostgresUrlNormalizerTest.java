package com.quizroyale.quiz_royale.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.env.MockEnvironment;

import java.sql.Driver;

import static org.assertj.core.api.Assertions.assertThat;

class PostgresUrlNormalizerTest {

    private static Driver loadPostgresDriver() throws Exception {
        return (Driver) Class.forName("org.postgresql.Driver")
                .getDeclaredConstructor()
                .newInstance();
    }

    @Test
    void normalize_stripsEmbeddedCredentialsFromJdbcPostgresUrlAndDriverAcceptsResult() throws Exception {
        Driver postgresDriver = loadPostgresDriver();
        String brokenNeonUrl =
                "jdbc:postgresql://neondb_owner:dummy-secret-pass@ep-demo-pooler.c-5.aws.neon.tech/neondb?sslmode=require&channel_binding=require";

        assertThat(postgresDriver.acceptsURL(brokenNeonUrl)).isFalse();

        PostgresUrlNormalizer.NormalizedJdbcUrl normalized = PostgresUrlNormalizer.normalize(brokenNeonUrl);

        assertThat(normalized.jdbcUrl()).isEqualTo(
                "jdbc:postgresql://ep-demo-pooler.c-5.aws.neon.tech/neondb?sslmode=require&channel_binding=require"
        );
        assertThat(normalized.username()).isEqualTo("neondb_owner");
        assertThat(normalized.password()).isEqualTo("dummy-secret-pass");
        assertThat(postgresDriver.acceptsURL(normalized.jdbcUrl())).isTrue();
    }

    @Test
    void normalize_convertsRawPostgresAndPostgresqlSchemesToJdbc() throws Exception {
        Driver postgresDriver = loadPostgresDriver();

        String rawPostgresql = "postgresql://alice:secret123@db.example.com:5432/quizdb?sslmode=require";
        PostgresUrlNormalizer.NormalizedJdbcUrl fromPostgresql = PostgresUrlNormalizer.normalize(rawPostgresql);

        assertThat(fromPostgresql.jdbcUrl()).isEqualTo("jdbc:postgresql://db.example.com:5432/quizdb?sslmode=require");
        assertThat(fromPostgresql.username()).isEqualTo("alice");
        assertThat(fromPostgresql.password()).isEqualTo("secret123");
        assertThat(postgresDriver.acceptsURL(fromPostgresql.jdbcUrl())).isTrue();

        String rawPostgres = "postgres://bob:pass456@dpg-demo.render.com/quizdb";
        PostgresUrlNormalizer.NormalizedJdbcUrl fromPostgres = PostgresUrlNormalizer.normalize(rawPostgres);

        assertThat(fromPostgres.jdbcUrl()).isEqualTo("jdbc:postgresql://dpg-demo.render.com/quizdb");
        assertThat(fromPostgres.username()).isEqualTo("bob");
        assertThat(fromPostgres.password()).isEqualTo("pass456");
        assertThat(postgresDriver.acceptsURL(fromPostgres.jdbcUrl())).isTrue();
    }

    @Test
    void normalize_decodesPercentEncodedCredentialsWhilePreservingPlusSign() {
        String encodedUrl = "postgresql://user%40domain:p%40ss+word%231@localhost:5432/quiz_royale";

        PostgresUrlNormalizer.NormalizedJdbcUrl normalized = PostgresUrlNormalizer.normalize(encodedUrl);

        assertThat(normalized.jdbcUrl()).isEqualTo("jdbc:postgresql://localhost:5432/quiz_royale");
        assertThat(normalized.username()).isEqualTo("user@domain");
        assertThat(normalized.password()).isEqualTo("p@ss+word#1");
    }

    @Test
    void normalize_leavesCleanJdbcAndH2UrlsUntouched() {
        String cleanPg = "jdbc:postgresql://localhost:5432/quiz_royale";
        PostgresUrlNormalizer.NormalizedJdbcUrl pgResult = PostgresUrlNormalizer.normalize(cleanPg);
        assertThat(pgResult.jdbcUrl()).isEqualTo(cleanPg);
        assertThat(pgResult.username()).isNull();
        assertThat(pgResult.password()).isNull();

        String h2Url = "jdbc:h2:mem:quiz_royale;DB_CLOSE_DELAY=-1";
        PostgresUrlNormalizer.NormalizedJdbcUrl h2Result = PostgresUrlNormalizer.normalize(h2Url);
        assertThat(h2Result.jdbcUrl()).isEqualTo(h2Url);
        assertThat(h2Result.username()).isNull();
        assertThat(h2Result.password()).isNull();
    }

    @Test
    void applyNormalization_replacesProdPlaceholdersWhenEnvCredsUnset() {
        DataSourceProperties properties = new DataSourceProperties();
        properties.setUrl("jdbc:postgresql://neondb_owner:neonpass@ep-demo.aws.neon.tech/neondb?sslmode=require");
        properties.setUsername("quizuser");
        properties.setPassword("quizpass");

        MockEnvironment environment = new MockEnvironment();

        DatabaseUrlConfig.applyNormalization(properties, environment);

        assertThat(properties.getUrl()).isEqualTo("jdbc:postgresql://ep-demo.aws.neon.tech/neondb?sslmode=require");
        assertThat(properties.getUsername()).isEqualTo("neondb_owner");
        assertThat(properties.getPassword()).isEqualTo("neonpass");
    }

    @Test
    void applyNormalization_preservesExplicitEnvCredentialsWhenProvided() {
        DataSourceProperties properties = new DataSourceProperties();
        properties.setUrl("postgresql://url_user:url_pass@ep-demo.aws.neon.tech/neondb?sslmode=require");
        properties.setUsername("explicit_user");
        properties.setPassword("explicit_pass");

        MockEnvironment environment = new MockEnvironment()
                .withProperty("DB_USER", "explicit_user")
                .withProperty("DB_PASSWORD", "explicit_pass");

        DatabaseUrlConfig.applyNormalization(properties, environment);

        assertThat(properties.getUrl()).isEqualTo("jdbc:postgresql://ep-demo.aws.neon.tech/neondb?sslmode=require");
        assertThat(properties.getUsername()).isEqualTo("explicit_user");
        assertThat(properties.getPassword()).isEqualTo("explicit_pass");
    }

    @Test
    void beanPostProcessor_normalizesBoundDataSourcePropertiesInSpringContext() throws Exception {
        Driver postgresDriver = loadPostgresDriver();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            MockEnvironment env = new MockEnvironment()
                    .withProperty(
                            "spring.datasource.url",
                            "jdbc:postgresql://neondb_owner:neonpass@ep-demo.aws.neon.tech/neondb?sslmode=require&channel_binding=require"
                    )
                    .withProperty("spring.datasource.username", "quizuser")
                    .withProperty("spring.datasource.password", "quizpass");
            context.setEnvironment(env);
            context.register(TestDataSourcePropsConfig.class, DatabaseUrlConfig.class);
            context.refresh();

            DataSourceProperties bound = context.getBean(DataSourceProperties.class);
            assertThat(bound.getUrl()).isEqualTo(
                    "jdbc:postgresql://ep-demo.aws.neon.tech/neondb?sslmode=require&channel_binding=require"
            );
            assertThat(bound.getUsername()).isEqualTo("neondb_owner");
            assertThat(bound.getPassword()).isEqualTo("neonpass");
            assertThat(postgresDriver.acceptsURL(bound.getUrl())).isTrue();
        }
    }

    @Configuration
    @EnableConfigurationProperties(DataSourceProperties.class)
    static class TestDataSourcePropsConfig {
    }
}
