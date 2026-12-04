package com.memecreator.service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Names of new meme folders inside meme.output-dir: "20261204-021500_mondays_k3f9x2q8mz". The time keeps them sorted,
 * the label says what the set is about, and the random tail makes the name impossible to guess. The images are
 * served only to the set's owner (see GeneratedImageController); the tail is a second line of defence.
 */
public final class MemeFolders {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final char[] ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();
    /** 12 characters of 36: about 62 bits. */
    static final int TAIL = 12;

    private MemeFolders() {
    }

    /** @param label a slug such as "mondays" or "photo_mondays" (ASCII letters, digits, '-' and '_') */
    public static String newFolder(String label) {
        StringBuilder name = new StringBuilder(STAMP.format(LocalDateTime.now())).append('_').append(label).append('_');
        for (int i = 0; i < TAIL; i++) {
            name.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return name.toString();
    }
}
