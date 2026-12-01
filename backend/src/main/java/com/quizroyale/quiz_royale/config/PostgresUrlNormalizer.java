package com.quizroyale.quiz_royale.config;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Normalizes PostgreSQL connection strings copied from managed database dashboards
 * (such as Neon, Render, Supabase, or Railway) into a form accepted by {@code org.postgresql.Driver}.
 *
 * <p>{@code org.postgresql.Driver} rejects {@code postgres://}, {@code postgresql://}, and even
 * {@code jdbc:postgresql://user:password@host/db} URLs because embedded authority credentials
 * ({@code user:password@}) break driver URL parsing in pgjdbc / HikariCP.</p>
 */
public final class PostgresUrlNormalizer {

    private static final String JDBC_POSTGRES_PREFIX = "jdbc:postgresql://";
    private static final String POSTGRESQL_PREFIX = "postgresql://";
    private static final String POSTGRES_PREFIX = "postgres://";

    private PostgresUrlNormalizer() {
    }

    public record NormalizedJdbcUrl(String jdbcUrl, String username, String password) {
    }

    /**
     * Converts {@code postgres://}, {@code postgresql://}, or {@code jdbc:postgresql://user:pass@...}
     * strings into {@code jdbc:postgresql://host[:port]/db[?params]} with optional extracted
     * credentials. Non-PostgreSQL URLs (e.g. {@code jdbc:h2:...}) are returned unchanged.
     */
    public static NormalizedJdbcUrl normalize(String rawUrl) {
        if (rawUrl == null) {
            return new NormalizedJdbcUrl(null, null, null);
        }

        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) {
            return new NormalizedJdbcUrl(trimmed, null, null);
        }

        String lower = trimmed.toLowerCase(Locale.ROOT);
        int authorityStart;
        if (lower.startsWith(JDBC_POSTGRES_PREFIX)) {
            authorityStart = JDBC_POSTGRES_PREFIX.length();
        } else if (lower.startsWith(POSTGRESQL_PREFIX)) {
            authorityStart = POSTGRESQL_PREFIX.length();
        } else if (lower.startsWith(POSTGRES_PREFIX)) {
            authorityStart = POSTGRES_PREFIX.length();
        } else {
            return new NormalizedJdbcUrl(trimmed, null, null);
        }

        String afterScheme = trimmed.substring(authorityStart);
        int pathStart = findAuthorityEnd(afterScheme);
        String authority = afterScheme.substring(0, pathStart);
        String suffix = afterScheme.substring(pathStart);

        int atIndex = authority.lastIndexOf('@');
        if (atIndex < 0) {
            return new NormalizedJdbcUrl(JDBC_POSTGRES_PREFIX + authority + suffix, null, null);
        }

        String userInfo = authority.substring(0, atIndex);
        String hostAndPort = authority.substring(atIndex + 1);

        String username = null;
        String password = null;
        int colonIndex = userInfo.indexOf(':');
        if (colonIndex >= 0) {
            username = nonEmptyOrNull(percentDecode(userInfo.substring(0, colonIndex)));
            password = nonEmptyOrNull(percentDecode(userInfo.substring(colonIndex + 1)));
        } else {
            username = nonEmptyOrNull(percentDecode(userInfo));
        }

        return new NormalizedJdbcUrl(JDBC_POSTGRES_PREFIX + hostAndPort + suffix, username, password);
    }

    private static int findAuthorityEnd(String afterScheme) {
        int slashIdx = afterScheme.indexOf('/');
        int queryIdx = afterScheme.indexOf('?');
        if (slashIdx < 0 && queryIdx < 0) {
            return afterScheme.length();
        }
        if (slashIdx < 0) {
            return queryIdx;
        }
        if (queryIdx < 0) {
            return slashIdx;
        }
        return Math.min(slashIdx, queryIdx);
    }

    private static String nonEmptyOrNull(String value) {
        return (value == null || value.isEmpty()) ? null : value;
    }

    /**
     * Decodes {@code %XX} UTF-8 sequences without altering literal {@code +} characters
     * (unlike {@code URLDecoder}, which converts {@code +} to space in query strings).
     */
    private static String percentDecode(String input) {
        if (input == null || input.indexOf('%') < 0) {
            return input;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(input.length());
        int length = input.length();
        for (int i = 0; i < length; i++) {
            char ch = input.charAt(i);
            if (ch == '%' && i + 2 < length) {
                int high = Character.digit(input.charAt(i + 1), 16);
                int low = Character.digit(input.charAt(i + 2), 16);
                if (high >= 0 && low >= 0) {
                    bytes.write((high << 4) | low);
                    i += 2;
                    continue;
                }
            }
            byte[] utf8 = String.valueOf(ch).getBytes(StandardCharsets.UTF_8);
            bytes.write(utf8, 0, utf8.length);
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }
}
