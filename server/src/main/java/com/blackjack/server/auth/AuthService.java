package com.blackjack.server.auth;

import com.blackjack.protocol.ErrorCode;
import com.blackjack.server.RequestException;
import com.blackjack.server.db.Account;
import com.blackjack.server.db.AccountDao;
import com.blackjack.server.db.Database;
import com.blackjack.server.room.PlayerConnection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/** Registration, login and single-login enforcement. */
public class AuthService {
    public static final long STARTING_CHIPS = 1000;
    public static final int MIN_PASSWORD_LENGTH = 6;
    private static final Pattern USERNAME_PATTERN = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final String UNIQUE_VIOLATION = "23505"; // SQL state for a duplicate key

    private final Database db;
    private final AccountDao accounts;
    private final PasswordHasher hasher;
    private final SessionRegistry sessions;
    // Checked against when the username doesn't exist, so "no such user" takes as long
    // as "wrong password" and timing doesn't reveal which usernames exist.
    private final String dummyHash;

    public AuthService(Database db, AccountDao accounts, PasswordHasher hasher, SessionRegistry sessions) {
        this.db = Objects.requireNonNull(db, "db");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.hasher = Objects.requireNonNull(hasher, "hasher");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.dummyHash = hasher.hash("dummy-password".toCharArray());
    }

    public Account register(String username, char[] password, PlayerConnection conn) {
        if (username == null || !USERNAME_PATTERN.matcher(username).matches()) {
            throw new RequestException(ErrorCode.INVALID_USERNAME);
        }
        if (password == null || password.length < MIN_PASSWORD_LENGTH) {
            throw new RequestException(ErrorCode.INVALID_PASSWORD);
        }
        String hashed = hasher.hash(password); // slow, so done outside the transaction

        Account account;
        try {
            account = db.inTransaction(c -> accounts.insert(c, username, hashed, STARTING_CHIPS));
        } catch (RuntimeException e) {
            if (e.getCause() instanceof SQLException s && UNIQUE_VIOLATION.equals(s.getSQLState())) {
                throw new RequestException(ErrorCode.USERNAME_TAKEN);
            }
            throw e;
        }
        claimSession(account, conn);
        return account;
    }

    public Account login(String username, char[] password, PlayerConnection conn) {
        if (username == null || password == null) {
            throw new RequestException(ErrorCode.BAD_CREDENTIALS);
        }
        Optional<Account> found = db.inTransaction(c -> accounts.findByUsername(c, username));
        boolean passwordOk = hasher.verify(password, found.map(Account::passwordHash).orElse(dummyHash));
        if (found.isEmpty() || !passwordOk) {
            throw new RequestException(ErrorCode.BAD_CREDENTIALS); 
        }
        Account account = found.get();
        claimSession(account, conn);
        return account;
    }

    public void logout(Account account, PlayerConnection conn) {
        sessions.logout(account.id(), conn);
    }

    private void claimSession(Account account, PlayerConnection conn) {
        if (!sessions.tryLogin(account.id(), conn)) {
            throw new RequestException(ErrorCode.ALREADY_LOGGED_IN);
        }
    }
}
