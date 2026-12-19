package com.ratelimiter.config.security;

import java.util.regex.Pattern;

/**
 * One admin account. The password value is an existing bcrypt hash, never a plaintext password.
 */
public record AdminProperties(String username, String passwordBcrypt) {

    private static final Pattern BCRYPT = Pattern.compile("^\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$");

    public AdminProperties {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("ADMIN_USERNAME is required");
        }
        if (passwordBcrypt == null || !BCRYPT.matcher(passwordBcrypt).matches()) {
            throw new IllegalArgumentException("ADMIN_PASSWORD_BCRYPT must be a bcrypt hash");
        }
    }
}
