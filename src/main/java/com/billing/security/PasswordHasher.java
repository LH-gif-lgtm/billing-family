package com.billing.security;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class PasswordHasher {
    public static final int ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BITS = 256;
    private final SecureRandom random = new SecureRandom();

    public Hash create(char[] secret) {
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        return new Hash(salt, derive(secret, salt, ITERATIONS), ITERATIONS);
    }

    public boolean matches(char[] secret, byte[] salt, byte[] expected, int iterations) {
        return MessageDigest.isEqual(expected, derive(secret, salt, iterations));
    }

    private byte[] derive(char[] secret, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(secret, salt, iterations, HASH_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("当前Java运行环境不支持安全密码哈希。", e);
        } finally {
            spec.clearPassword();
        }
    }

    public record Hash(byte[] salt, byte[] value, int iterations) { }
}
