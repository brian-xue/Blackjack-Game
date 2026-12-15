package com.blackjack.server.auth;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Tests for salted PBKDF2 hashing. Uses few iterations so the tests run fast. */
public class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher(1_000);

    @Test
    void verifyAcceptsRightPasswordAndRejectsWrongOne() {
        String stored = hasher.hash("secret123".toCharArray());
        assertTrue(hasher.verify("secret123".toCharArray(), stored));
        assertFalse(hasher.verify("secret124".toCharArray(), stored));
        assertFalse(hasher.verify("".toCharArray(), stored));
    }

    @Test
    void samePasswordGivesDifferentHashes() {
        String a = hasher.hash("secret123".toCharArray());
        String b = hasher.hash("secret123".toCharArray());
        assertNotEquals(a, b); // random salt each time
        assertTrue(hasher.verify("secret123".toCharArray(), a));
        assertTrue(hasher.verify("secret123".toCharArray(), b));
    }

    @Test
    void storedFormatIsIterationsSaltHash() {
        String[] parts = hasher.hash("secret123".toCharArray()).split(":");
        assertEquals(3, parts.length);
        assertEquals("1000", parts[0]);
        assertFalse(parts[0].contains("secret"));
    }

    @Test
    void verifyUsesIterationsStoredInTheHash() {
        // a hash made with different settings still verifies
        String stored = new PasswordHasher(2_000).hash("secret123".toCharArray());
        assertTrue(hasher.verify("secret123".toCharArray(), stored));
    }

    @Test
    void passwordArrayIsClearedAfterUse() {
        char[] pw = "secret123".toCharArray();
        String stored = hasher.hash(pw);
        assertArrayEquals(new char[9], pw);

        char[] pw2 = "secret123".toCharArray();
        hasher.verify(pw2, stored);
        assertArrayEquals(new char[9], pw2);
    }

    @Test
    void rejectsBadInput() {
        assertThrows(IllegalArgumentException.class, () -> new PasswordHasher(0));
        assertThrows(NullPointerException.class, () -> hasher.hash(null));
        assertThrows(IllegalArgumentException.class, () -> hasher.verify("x".toCharArray(), "not-a-hash"));
    }
}
