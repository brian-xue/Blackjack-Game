package com.blackjack.server.room;

import java.security.SecureRandom;
import java.lang.StringBuilder;

/** Generates unique, human-friendly room codes. See implementation.md. */
public class RoomCodeGenerator {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";  // no 0/O, 1/I
    private final SecureRandom random = new SecureRandom();
    public String next(){ //6 random characters from ALPHABET
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            int index = random.nextInt(ALPHABET.length());
            sb.append(ALPHABET.charAt(index));
        }
        return sb.toString();

    }
}
