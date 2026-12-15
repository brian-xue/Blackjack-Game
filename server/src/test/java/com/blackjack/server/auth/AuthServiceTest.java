package com.blackjack.server.auth;

import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.protocol.ErrorCode;
import com.blackjack.protocol.Message;
import com.blackjack.server.RequestException;
import com.blackjack.server.db.Account;
import com.blackjack.server.db.AccountDao;
import com.blackjack.server.db.Database;
import com.blackjack.server.room.PlayerConnection;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Tests for registration, login and single-login enforcement, on an in-memory H2 database. */
public class AuthServiceTest {

    private Database db;
    private SessionRegistry sessions;
    private AuthService auth;

    @BeforeEach
    void setUp() {
        db = new Database("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        db.init();
        sessions = new SessionRegistry();
        auth = new AuthService(db, new AccountDao(), new PasswordHasher(1_000), sessions);
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    // ---- helpers ----

    /** A stand-in for a socket connection. AuthService only uses it as a key in SessionRegistry. */
    private static PlayerConnection conn() {
        return new PlayerConnection() {
            @Override public long accountId() { return -1; }
            @Override public String username() { return null; }
            @Override public void send(Message message) { }
            @Override public boolean isOpen() { return true; }
        };
    }

    private static char[] pw(String s) {
        return s.toCharArray();
    }

    private static void assertCode(ErrorCode expected, Runnable action) {
        RequestException e = assertThrows(RequestException.class, action::run);
        assertEquals(expected, e.code());
    }

    // ---- register ----

    @Test
    void registerCreatesAccountWithStartingChipsAndLogsIn() {
        Account a = auth.register("alice", pw("secret123"), conn());
        assertEquals("alice", a.username());
        assertEquals(AuthService.STARTING_CHIPS, a.chips());
        assertNotNull(a.createdAt());
        assertFalse(a.passwordHash().contains("secret123"));
        assertTrue(sessions.isOnline(a.id()));
    }

    @Test
    void duplicateUsernameIsTaken() {
        PlayerConnection c1 = conn();
        Account a = auth.register("alice", pw("secret123"), c1);
        auth.logout(a, c1);
        assertCode(ErrorCode.USERNAME_TAKEN, () -> auth.register("alice", pw("other123"), conn()));
    }

    @Test
    void concurrentRegistrationOfSameNameLetsExactlyOneWin() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<String> attempt = () -> {
            start.await();
            try {
                auth.register("racer", pw("secret123"), conn());
                return "ok";
            } catch (RequestException e) {
                return e.code().name();
            }
        };
        try {
            Future<String> f1 = pool.submit(attempt);
            Future<String> f2 = pool.submit(attempt);
            start.countDown();
            String r1 = f1.get(30, TimeUnit.SECONDS);
            String r2 = f2.get(30, TimeUnit.SECONDS);
            assertEquals(1, (r1.equals("ok") ? 1 : 0) + (r2.equals("ok") ? 1 : 0));
            assertTrue(r1.equals("USERNAME_TAKEN") || r2.equals("USERNAME_TAKEN"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void invalidUsernamesAreRejected() {
        for (String bad : new String[] {"ab", "a".repeat(17), "has space", "dash-name", "名字abc", "", null}) {
            assertCode(ErrorCode.INVALID_USERNAME, () -> auth.register(bad, pw("secret123"), conn()));
        }
        // the edges are fine
        auth.register("abc", pw("secret123"), conn());
        auth.register("a_b_c_d_e_f_g_h_", pw("secret123"), conn());
    }

    @Test
    void shortOrMissingPasswordIsRejected() {
        assertCode(ErrorCode.INVALID_PASSWORD, () -> auth.register("alice", pw("12345"), conn()));
        assertCode(ErrorCode.INVALID_PASSWORD, () -> auth.register("alice", null, conn()));
        auth.register("alice", pw("123456"), conn()); // exactly the minimum is fine
    }

    // ---- login ----

    @Test
    void loginWithRightPasswordWorks() {
        PlayerConnection c1 = conn();
        Account registered = auth.register("alice", pw("secret123"), c1);
        auth.logout(registered, c1);

        Account a = auth.login("alice", pw("secret123"), conn());
        assertEquals(registered.id(), a.id());
        assertTrue(sessions.isOnline(a.id()));
    }

    @Test
    void wrongPasswordAndUnknownUserGiveTheSameError() {
        PlayerConnection c1 = conn();
        auth.logout(auth.register("alice", pw("secret123"), c1), c1);

        assertCode(ErrorCode.BAD_CREDENTIALS, () -> auth.login("alice", pw("wrong-pw"), conn()));
        assertCode(ErrorCode.BAD_CREDENTIALS, () -> auth.login("nobody", pw("secret123"), conn()));
        assertCode(ErrorCode.BAD_CREDENTIALS, () -> auth.login(null, pw("secret123"), conn()));
        assertCode(ErrorCode.BAD_CREDENTIALS, () -> auth.login("alice", null, conn()));
    }

    @Test
    void secondLoginOfSameAccountIsRefused() {
        Account a = auth.register("alice", pw("secret123"), conn()); // logged in by register
        assertCode(ErrorCode.ALREADY_LOGGED_IN, () -> auth.login("alice", pw("secret123"), conn()));
        assertTrue(sessions.isOnline(a.id()));
    }

    @Test
    void afterLogoutTheAccountCanLogInAgain() {
        PlayerConnection c1 = conn();
        Account a = auth.register("alice", pw("secret123"), c1);
        auth.logout(a, c1);
        assertFalse(sessions.isOnline(a.id()));
        auth.login("alice", pw("secret123"), conn());
        assertTrue(sessions.isOnline(a.id()));
    }

    // ---- sessions ----

    @Test
    void oldConnectionCannotLogOutANewerOne() {
        PlayerConnection oldConn = conn();
        PlayerConnection newConn = conn();
        Account a = auth.register("alice", pw("secret123"), oldConn);
        auth.logout(a, oldConn);
        auth.login("alice", pw("secret123"), newConn);

        auth.logout(a, oldConn); // e.g. the old socket's cleanup runs late
        assertTrue(sessions.isOnline(a.id()));
        auth.logout(a, newConn);
        assertFalse(sessions.isOnline(a.id()));
    }

    @Test
    void tryLoginIsAtomic() throws Exception {
        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            @SuppressWarnings("unchecked")
            Future<Boolean>[] results = new Future[threads];
            for (int i = 0; i < threads; i++) {
                results[i] = pool.submit(() -> {
                    start.await();
                    return sessions.tryLogin(42L, conn());
                });
            }
            start.countDown();
            int wins = 0;
            for (Future<Boolean> f : results) {
                if (f.get(10, TimeUnit.SECONDS)) {
                    wins++;
                }
            }
            assertEquals(1, wins);
        } finally {
            pool.shutdownNow();
        }
    }
}
