package com.blackjack.server.db;

import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.engine.card.Card;
import com.blackjack.engine.card.Rank;
import com.blackjack.engine.card.Suit;
import com.blackjack.engine.game.HandResult;
import com.blackjack.engine.rules.Outcome;
import com.blackjack.protocol.ErrorCode;
import com.blackjack.server.RequestException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Transaction and rollback tests for chip operations, on an in-memory H2 database. */
public class ChipLedgerTest {

    private Database db;
    private AccountDao accounts;
    private ChipLedger ledger;

    @BeforeEach
    void setUp() {
        // a fresh, uniquely named in-memory database per test
        db = new Database("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        db.init();
        accounts = new AccountDao();
        ledger = new ChipLedger(db, accounts, new HandHistoryDao());
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    // ---- helpers ----

    private long newAccount(String username, long chips) {
        return db.inTransaction(c -> accounts.insert(c, username, "hash", chips)).id();
    }

    private static HandResult result(String player, int index, long bet, Outcome outcome) {
        long payback = outcome.payback(bet);
        List<Card> cards = List.of(new Card(Rank.TEN, Suit.SPADES), new Card(Rank.NINE, Suit.HEARTS));
        return new HandResult(player, index, cards, bet, outcome, payback, payback - bet);
    }

    private int historyRows(long accountId) {
        return db.inTransaction(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT COUNT(*) FROM hand_history WHERE account_id = ?")) {
                ps.setLong(1, accountId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getInt(1);
                }
            }
        });
    }

    // ---- debit ----

    @Test
    void debitTakesChipsAndRejectsOverdraft() {
        long id = newAccount("alice", 100);

        assertEquals(70, ledger.debit(id, 30));
        assertEquals(70, ledger.balance(id));

        RequestException e = assertThrows(RequestException.class, () -> ledger.debit(id, 200));
        assertEquals(ErrorCode.INSUFFICIENT_CHIPS, e.code());
        assertEquals(70, ledger.balance(id)); // unchanged after the failed debit
    }

    @Test
    void debitOfExactBalanceLeavesZero() {
        long id = newAccount("bob", 50);
        assertEquals(0, ledger.debit(id, 50));
        assertThrows(RequestException.class, () -> ledger.debit(id, 2));
    }

    @Test
    void debitRejectsNonPositiveAmounts() {
        long id = newAccount("carol", 100);
        assertThrows(IllegalArgumentException.class, () -> ledger.debit(id, 0));
        assertThrows(IllegalArgumentException.class, () -> ledger.debit(id, -10));
        assertEquals(100, ledger.balance(id));
    }

    @Test
    void wrappersDebitToo() {
        long id = newAccount("dave", 100);
        assertEquals(90, ledger.placeBet(id, 10));
        assertEquals(80, ledger.doubleDown(id, 10));
        assertEquals(70, ledger.split(id, 10));
    }

    // ---- settle ----

    @Test
    void settlePaysEveryHandAndWritesHistory() {
        long a = newAccount("alice", 1000);
        long b = newAccount("bob", 1000);
        ledger.debit(a, 100);
        ledger.debit(b, 100);

        Map<Long, Long> balances = ledger.settle("ROOM01", "r1", List.of(
                new ChipLedger.SettledHand(a, result("alice", 0, 100, Outcome.WIN)),   // pays 200
                new ChipLedger.SettledHand(b, result("bob", 0, 100, Outcome.LOSS))));  // pays 0

        assertEquals(1100, balances.get(a));
        assertEquals(900, balances.get(b));
        assertEquals(1100, ledger.balance(a));
        assertEquals(900, ledger.balance(b));
        assertEquals(1, historyRows(a));
        assertEquals(1, historyRows(b));
    }

    @Test
    void settleSumsSplitHandsForOneAccount() {
        long a = newAccount("alice", 1000);
        ledger.debit(a, 200); // bet + split

        Map<Long, Long> balances = ledger.settle("ROOM01", "r1", List.of(
                new ChipLedger.SettledHand(a, result("alice", 0, 100, Outcome.WIN)),    // 200
                new ChipLedger.SettledHand(a, result("alice", 1, 100, Outcome.PUSH))));  // 100

        assertEquals(1100, balances.get(a));
        assertEquals(2, historyRows(a));
    }

    @Test
    void failedHistoryInsertRollsBackEveryBalance() {
        long a = newAccount("alice", 1000);
        long b = newAccount("bob", 1000);

        HandResult broken = new HandResult("bob", 0, null, 100, Outcome.WIN, 200, 100); // null cards → NOT NULL fails
        assertThrows(RuntimeException.class, () -> ledger.settle("ROOM01", "r1", List.of(
                new ChipLedger.SettledHand(a, result("alice", 0, 100, Outcome.WIN)),
                new ChipLedger.SettledHand(b, broken))));

        // alice was credited first inside the transaction, but the rollback undid it
        assertEquals(1000, ledger.balance(a));
        assertEquals(1000, ledger.balance(b));
        assertEquals(0, historyRows(a));
        assertEquals(0, historyRows(b));
    }

    @Test
    void historyReadsBackWhatSettleWrote() {
        long a = newAccount("alice", 1000);
        ledger.settle("ROOM01", "r1", List.of(
                new ChipLedger.SettledHand(a, result("alice", 0, 100, Outcome.WIN))));
        ledger.settle("ROOM01", "r2", List.of(
                new ChipLedger.SettledHand(a, result("alice", 0, 50, Outcome.LOSS))));

        HandHistoryDao history = new HandHistoryDao();
        List<HandResult> recent = db.inTransaction(c -> history.recentForAccount(c, a, 10));
        assertEquals(2, recent.size());
        HandResult newest = recent.get(0);
        assertEquals("alice", newest.playerId());
        assertEquals(Outcome.LOSS, newest.outcome());
        assertEquals(50, newest.bet());
        assertEquals(-50, newest.netChange());
        assertEquals(0, newest.payback());
        assertEquals(List.of(new Card(Rank.TEN, Suit.SPADES), new Card(Rank.NINE, Suit.HEARTS)), newest.cards());
        assertEquals(Outcome.WIN, recent.get(1).outcome());
    }

    @Test
    void settleRejectsEmptyList() {
        assertThrows(IllegalArgumentException.class, () -> ledger.settle("ROOM01", "r1", List.of()));
    }

    @Test
    void databaseRefusesNegativeBalance() {
        long a = newAccount("alice", 10);
        // bypass the Java check: the CHECK (chips >= 0) constraint is the safety net
        assertThrows(RuntimeException.class,
                () -> db.inTransaction(c -> { accounts.updateBalance(c, a, -1); return null; }));
        assertEquals(10, ledger.balance(a));
    }

    // ---- concurrency ----

    @Test
    void concurrentDebitsNeverOverdraw() throws Exception {
        long id = newAccount("alice", 100);
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();
        try {
            Future<?>[] futures = new Future<?>[threads];
            for (int i = 0; i < threads; i++) {
                futures[i] = pool.submit(() -> {
                    start.await();
                    try {
                        ledger.debit(id, 10);
                        ok.incrementAndGet();
                    } catch (RequestException e) {
                        assertEquals(ErrorCode.INSUFFICIENT_CHIPS, e.code());
                        insufficient.incrementAndGet();
                    }
                    return null;
                });
            }
            start.countDown(); // release all threads at once
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS); // rethrows anything unexpected (e.g. a lock timeout)
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(10, ok.get());
        assertEquals(10, insufficient.get());
        assertEquals(0, ledger.balance(id));
    }
}
