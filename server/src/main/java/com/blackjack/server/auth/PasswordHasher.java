package com.blackjack.server.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Salted PBKDF2 password hashing and verification. See implementation.md. */
public class PasswordHasher {
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final int DEFAULT_ITERATIONS = 600_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_LENGTH_BITS = 256;
    private static final SecureRandom SHARED_RANDOM = new SecureRandom();

    private final int iterations;
    public PasswordHasher()     {
        this(DEFAULT_ITERATIONS);
    }               // default iterations
    public PasswordHasher(int iterations)   {
        if (iterations <= 0) {
            throw new IllegalArgumentException("iterations must be positive, got " + iterations);
        }
        this.iterations = iterations;
    }   
    public String hash(char[] password)    {
        Objects.requireNonNull(password, "password must not be null");
        try{
            byte[] salt = new byte[SALT_BYTES];
            SHARED_RANDOM.nextBytes(salt);
            byte[] derived = pbkdf2(password, salt, iterations, KEY_LENGTH_BITS);
            Base64.Encoder encoder = Base64.getEncoder();
            return this.iterations + ":" + encoder.encodeToString(salt) + ":" + encoder.encodeToString(derived);
        } finally{
            Arrays.fill(password, '\0'); // clear password from memory
        }
    }  
    public boolean verify(char[] password, String stored){
        String[] parts = stored.split(":");
        if (parts.length != 3) {
            throw new IllegalArgumentException("stored password must have 3 parts separated by ':', got " + stored);
        }
        int iterations = Integer.parseInt(parts[0]);
        byte[] salt = Base64.getDecoder().decode(parts[1]);
        byte[] derivedStored = Base64.getDecoder().decode(parts[2]);
        try {
            byte[] derivedInput = pbkdf2(password, salt, iterations, derivedStored.length* 8);
            return MessageDigest.isEqual(derivedInput, derivedStored);
        } finally {
            Arrays.fill(password, '\0'); // clear password from memory
        }
    }

    private static byte[] pbkdf2(char[] password, byte[] salt, int iterations, int keyLengthBits) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, keyLengthBits);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance(ALGORITHM);
            return skf.generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("PBKDF2 algorithm unavailable", e);
        } finally {
            spec.clearPassword();
        }
    }

}
