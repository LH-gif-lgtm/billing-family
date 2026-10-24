package com.billing.intelligence.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

/** Stable anonymous keys derived only from algorithm version and resource ids. */
public final class FindingKeys {
    private FindingKeys() { }

    public static String of(String algorithmVersion, long... resourceIds) {
        long[] sorted = resourceIds.clone();
        Arrays.sort(sorted);
        StringBuilder input = new StringBuilder(algorithmVersion);
        for (long id : sorted) {
            input.append(':').append(id);
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(
                    input.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("当前 Java 运行时缺少 SHA-256", e);
        }
    }
}
