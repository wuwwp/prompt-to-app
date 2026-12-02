package com.onetoall.deploy;

import java.security.SecureRandom;
import java.util.regex.Pattern;

/**
 * 部署标识的唯一格式定义：发布时生成、访问时校验，两边用同一份规则。
 */
public final class DeployKeys {

    public static final int LENGTH = 12;

    private static final String ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz";
    private static final Pattern PATTERN = Pattern.compile("[0-9a-z]{" + LENGTH + "}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private DeployKeys() {
    }

    public static String generate() {
        StringBuilder builder = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            builder.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }

    public static boolean isValid(String key) {
        return key != null && PATTERN.matcher(key).matches();
    }
}
