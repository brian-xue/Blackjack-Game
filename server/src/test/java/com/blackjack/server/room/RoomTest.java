package com.blackjack.server.room;

import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.engine.card.Card;
import com.blackjack.engine.card.Shoe;
import com.blackjack.engine.game.HandResult;
import com.blackjack.engine.game.RoundPhase;
import com.blackjack.engine.rules.Action;
import com.blackjack.engine.rules.Outcome;
import com.blackjack.protocol.ErrorCode;
import com.blackjack.protocol.Message;
import com.blackjack.protocol.MessageType;
import com.blackjack.protocol.Payloads;
import com.blackjack.protocol.SeatView;
import com.blackjack.protocol.TableSnapshot;
import com.blackjack.server.RequestException;
import com.blackjack.server.db.AccountDao;
import com.blackjack.server.db.ChipLedger;
import com.blackjack.server.db.Database;
import com.blackjack.server.db.HandHistoryDao;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Room tests with fake connections, a real in-memory database and fixed-order shoes. */
public class RoomTest {

    private Database db;
    private AccountDao accounts;
    private HandHistoryDao history;
    private ChipLedger ledger;
    private TurnTimer timer;
    private final AtomicReference<String> emptied = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        db = new Database("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        db.init();
        accounts = new AccountDao();
        history = new HandHistoryDao();
        ledger = new ChipLedger(db, accounts, history);
        timer = new TurnTimer();
    }

    @AfterEach
    void tearDown() {
        timer.shutdown();
        db.close();
    }

    // ---- fakes and helpers ----

    /** Records every message it is sent. */
    static final class FakeConn implements PlayerConnection {
        final long id;
        final String name;
        final List<Message> inbox = new CopyOnWriteArrayList<>();
        volatile boolean leftRoom;

        FakeConn(long id, String name) {
            this.id = id;
            this.name = name;
        }

        @Override public long accountId() { return id; }
        @Override public String username() { return name; }
        @Override public void send(Message m) { inbox.add(m); }
        @Override public boolean isOpen() { return true; }
        @Override public void leftRoom() { leftRoom = true; }

        List<Message> of(MessageType type) {
            return inbox.stream().filter(m -> m.type() == type).toList();
        }

        <T> T last(MessageType type, Class<T> cls) {
            List<Message> list = of(type);
            assertFalse(list.isEmpty(), name + " never got " + type);
            return list.get(list.size() - 1).payloadAs(cls);
        }
    }

    private FakeConn player(String name, long chips) {
        long id = db.inTransaction(c -> accounts.insert(c, name, "hash", chips)).id();
        return new FakeConn(id, name);
    }

    /** Cards in the order they are drawn, e.g. "10S", "AH". */
    private static Shoe shoe(String... labels) {
        return Shoe.ofFixedOrder(Arrays.stream(labels).map(Card::fromLabel).toList());
    }

    private Room room(boolean solo, FakeConn host, Shoe shoe) {
        return new Room("ABC234", solo, host, ledger, timer, shoe, emptied::set);
    }

    private long balance(FakeConn p) {
        return ledger.balance(p.id);
    }

    private List<HandResult> historyOf(FakeConn p) {
        return db.inTransaction(c -> history.recentForAccount(c, p.id, 10));
    }

    private static void assertError(ErrorCode expected, Executable call) {
        RequestException e = assertThrows(RequestException.class, call);
        assertEquals(expected, e.code());
    }

    private static SeatView seat(TableSnapshot snap, String name) {
        return snap.seats().stream().filter(s -> s.username().equals(name)).findFirst().orElseThrow();
    }

    /** alice (host) and bob, both bet 10. Alice 16 is first to act; bob has 17; dealer shows 7 and has 17. */
    private Room twoPlayerRoundInPlay(FakeConn alice, FakeConn bob) {
        Room room = room(false, alice, shoe("10S", "9H", "7C", "6D", "8S", "10H", "2C", "3C"));
        room.join(bob);
        room.startGame(alice);
        room.placeBet(alice, 10);
        room.placeBet(bob, 10);
        assertEquals(RoomState.PLAYING, room.state());
        return room;
    }


    @Test
    void twoPlayersJoiningTheLastSeatAtOnceExactlyOneGetsRoomFull() throws Exception {
        FakeConn host = player("host", 1000);
        Room room = room(false, host, shoe("2C"));
        room.join(player("p2", 1000));
        room.join(player("p3", 1000));

        FakeConn a = player("a", 1000), b = player("b", 1000);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<ErrorCode>> results = List.of(a, b).stream().map(p -> pool.submit(() -> {
                go.await();
                try {
                    room.join(p);
                    return (ErrorCode) null;
                } catch (RequestException e) {
                    return e.code();
                }
            })).toList();
            go.countDown();

            int full = 0, joined = 0;
            for (Future<ErrorCode> f : results) {
                ErrorCode code = f.get(5, TimeUnit.SECONDS);
                if (code == null) joined++;
                else if (code == ErrorCode.ROOM_FULL) full++;
            }
            assertEquals(1, joined);
            assertEquals(1, full);
            assertEquals(4, room.snapshotFor(host).seats().size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void actionFromThePlayerWhoseTurnItIsNotIsRejectedAndChangesNothing() {
        FakeConn alice = player("alice", 1000), bob = player("bob", 1000);
        Room room = twoPlayerRoundInPlay(alice, bob);
        long seq = room.turnSeq();

        assertError(ErrorCode.NOT_YOUR_TURN, () -> room.handleAction(bob, Action.HIT));

        TableSnapshot snap = room.snapshotFor(alice);
        assertEquals("alice", snap.currentTurnPlayer());
        assertEquals(2, seat(snap, "bob").hands().get(0).cards().size());
        assertEquals(seq, room.turnSeq());
    }

    @Test
    void disconnectOfTheCurrentPlayerMovesTheTurnOnAndTheRoundStillSettles() {
        FakeConn alice = player("alice", 1000), bob = player("bob", 1000);
        Room room = twoPlayerRoundInPlay(alice, bob);

        room.onDisconnect(alice);
        TableSnapshot snap = room.snapshotFor(bob);
        assertEquals("bob", snap.currentTurnPlayer());
        assertFalse(seat(snap, "alice").connected());
        assertEquals("bob", room.hostUsername(), "host passes to a connected player");

        room.handleAction(bob, Action.STAND);   // bob 17 vs dealer 17

        // alice stood on 16 and lost; her chips and history were still recorded
        assertEquals(990, balance(alice));
        assertEquals(1000, balance(bob));        // push
        List<HandResult> aliceHistory = historyOf(alice);
        assertEquals(1, aliceHistory.size());
        assertEquals(Outcome.LOSS, aliceHistory.get(0).outcome());
        assertEquals(Outcome.PUSH, historyOf(bob).get(0).outcome());

        // after settlement alice's seat is gone and the next round is open
        snap = room.snapshotFor(bob);
        assertEquals(List.of("bob"), snap.seats().stream().map(SeatView::username).toList());
        assertEquals(RoomState.BETTING, room.state());
        assertTrue(alice.of(MessageType.ROUND_RESULT).isEmpty(), "nothing is sent to a dropped player");
    }

    @Test
    void staleTurnTimerDoesNothingButTheCurrentOneForcesAStand() {
        FakeConn alice = player("alice", 1000), bob = player("bob", 1000);
        Room room = twoPlayerRoundInPlay(alice, bob);
        long aliceSeq = room.turnSeq();

        room.handleAction(alice, Action.STAND);
        room.onTurnTimeout(aliceSeq);   // alice's old timer fires late

        assertEquals("bob", room.snapshotFor(bob).currentTurnPlayer());
        assertEquals(RoomState.PLAYING, room.state());

        room.onTurnTimeout(room.turnSeq());   // bob's real timer
        assertEquals(RoomState.BETTING, room.state());
        assertEquals(2, room.roundNumber());
    }

    @Test
    void soloRoomStartsBettingWithNoTimerAndRefusesJoins() {
        FakeConn alice = player("alice", 1000);
        Room room = room(true, alice, shoe("2C"));
        room.startGame(alice);   // RoomManager does this for solo rooms

        assertEquals(RoomState.BETTING, room.state());
        assertFalse(seat(room.snapshotFor(alice), "alice").sittingOut(), "she is expected to bet");
        assertEquals(0, timer.pendingCount(), "solo rooms have no bet timer");
        assertError(ErrorCode.ROOM_PRIVATE, () -> room.join(player("bob", 1000)));
        assertError(ErrorCode.ACTION_NOT_ALLOWED, () -> room.kick(alice, "bob"));
    }

    @Test
    void betLargerThanTheBalanceIsRejectedButASmallerOneIsStillAllowed() {
        FakeConn alice = player("alice", 50);
        Room room = room(true, alice, shoe("2C"));
        room.startGame(alice);

        assertError(ErrorCode.INSUFFICIENT_CHIPS, () -> room.placeBet(alice, 100));

        assertEquals(50, balance(alice));
        assertFalse(seat(room.snapshotFor(alice), "alice").sittingOut(), "she can still bet less");
        assertEquals(RoomState.BETTING, room.state());
        assertTrue(seat(room.snapshotFor(alice), "alice").hands().isEmpty(), "no bet, so no hand");
    }

    // ---- full rounds ----

    @Test
    void soloRoundPaysOutAndOpensTheNextRound() {
        FakeConn alice = player("alice", 1000);
        // alice 10+K = 20, dealer 9+7 = 16, dealer hits 10 and busts
        Room room = room(true, alice, shoe("10S", "9H", "KD", "7C", "10C"));
        room.startGame(alice);
        room.placeBet(alice, 100);

        assertEquals(900, alice.last(MessageType.BALANCE, Payloads.Balance.class).chips());
        assertEquals(RoomState.PLAYING, room.state());
        assertTrue(alice.of(MessageType.YOUR_TURN).isEmpty(), "solo has no turn timer");

        room.handleAction(alice, Action.STAND);

        // the table sent while the dealer plays says so, and shows the dealer's whole hand
        TableSnapshot dealerTurn = alice.of(MessageType.TABLE_STATE).stream()
                .map(m -> m.payloadAs(TableSnapshot.class))
                .filter(t -> "DEALER_TURN".equals(t.roomState()))
                .findFirst().orElseThrow();
        assertEquals(RoundPhase.DEALER_TURN, dealerTurn.phase());
        assertEquals(List.of("9H", "7C", "10C"), dealerTurn.dealerCards());
        assertEquals(26, dealerTurn.dealerValue());

        assertEquals(1100, balance(alice));
        Payloads.RoundResult result = alice.last(MessageType.ROUND_RESULT, Payloads.RoundResult.class);
        assertEquals(Outcome.WIN, result.lines().get(0).outcome());
        assertEquals(100, result.lines().get(0).netChange());
        assertEquals(1100, alice.last(MessageType.BALANCE, Payloads.Balance.class).chips());
        assertEquals(RoomState.BETTING, room.state());
        assertEquals(2, room.roundNumber());
    }

    @Test
    void doubleDownTakesTheExtraBetAndPaysDouble() {
        FakeConn alice = player("alice", 1000);
        // alice 5+6 = 11, doubles and draws 10 = 21; dealer 9+7 = 16 hits 10 and busts
        Room room = room(true, alice, shoe("5S", "9H", "6D", "7C", "10S", "10C"));
        room.startGame(alice);
        room.placeBet(alice, 500);
        assertTrue(seat(room.snapshotFor(alice), "alice").legalActions().contains(Action.DOUBLE_DOWN));

        room.handleAction(alice, Action.DOUBLE_DOWN);

        assertEquals(2000, balance(alice));   // 1000 - 500 - 500 + 2000
    }

    @Test
    void doubleDownIsHiddenAndRefusedWhenThePlayerCannotCoverIt() {
        FakeConn alice = player("alice", 500);
        Room room = room(true, alice, shoe("5S", "9H", "6D", "7C", "10S", "10C"));
        room.startGame(alice);
        room.placeBet(alice, 300);   // 200 left, less than the 300 a double needs

        SeatView mine = seat(room.snapshotFor(alice), "alice");
        assertFalse(mine.legalActions().contains(Action.DOUBLE_DOWN));
        assertTrue(mine.legalActions().contains(Action.HIT));

        assertError(ErrorCode.INSUFFICIENT_CHIPS, () -> room.handleAction(alice, Action.DOUBLE_DOWN));
        assertEquals(200, balance(alice));
        assertEquals(2, seat(room.snapshotFor(alice), "alice").hands().get(0).cards().size());
    }

    // ---- multiplayer flow ----

    @Test
    void holeCardIsHiddenAndOnlyTheCurrentPlayerSeesActions() {
        FakeConn alice = player("alice", 1000), bob = player("bob", 1000);
        Room room = twoPlayerRoundInPlay(alice, bob);

        TableSnapshot forAlice = room.snapshotFor(alice);
        assertEquals("7C", forAlice.dealerCards().get(0));
        assertNull(forAlice.dealerCards().get(1));
        assertNull(forAlice.dealerValue());
        assertFalse(seat(forAlice, "alice").legalActions().isEmpty());
        assertTrue(seat(forAlice, "bob").legalActions().isEmpty());
        assertTrue(seat(room.snapshotFor(bob), "alice").legalActions().isEmpty(), "bob can't see alice's buttons");

        assertEquals(1, alice.of(MessageType.YOUR_TURN).size());
        assertTrue(bob.of(MessageType.YOUR_TURN).isEmpty());
    }

    @Test
    void joiningDuringBettingSitsOutAndJoiningMidHandIsRefused() {
        FakeConn alice = player("alice", 1000), bob = player("bob", 1000);
        Room room = room(false, alice, shoe("10S", "7C", "6D", "10H", "2C"));
        room.startGame(alice);

        room.join(bob);
        assertTrue(seat(room.snapshotFor(bob), "bob").sittingOut(), "joined after betting opened");
        assertFalse(seat(room.snapshotFor(bob), "alice").sittingOut(), "alice hasn't bet yet but is playing");
        assertError(ErrorCode.ACTION_NOT_ALLOWED, () -> room.placeBet(bob, 10));

        room.placeBet(alice, 10);   // the only player in this round, so dealing starts
        assertEquals(RoomState.PLAYING, room.state());
        assertError(ErrorCode.ROOM_IN_PROGRESS, () -> room.join(player("carol", 1000)));
    }

    @Test
    void betTimerDealsForThoseWhoBetOrGoesBackToWaiting() {
        FakeConn alice = player("alice", 1000), bob = player("bob", 1000);
        Room room = room(false, alice, shoe("10S", "7C", "6D", "10H", "2C"));
        room.join(bob);

        room.startGame(alice);
        room.onBetTimeout(room.roundNumber());
        assertEquals(RoomState.WAITING, room.state(), "nobody bet");

        room.startGame(alice);
        room.placeBet(bob, 10);
        room.onBetTimeout(room.roundNumber() - 1);   // a stale timer from the last round
        assertEquals(RoomState.BETTING, room.state());
        room.onBetTimeout(room.roundNumber());
        assertEquals(RoomState.PLAYING, room.state());
        assertEquals("bob", room.snapshotFor(bob).currentTurnPlayer());
        assertTrue(seat(room.snapshotFor(bob), "alice").sittingOut());
    }

    @Test
    void lastPlayerStillToBetLeavingStartsTheDeal() {
        FakeConn alice = player("alice", 1000), bob = player("bob", 1000);
        Room room = room(false, alice, shoe("10S", "7C", "6D", "10H", "2C"));
        room.join(bob);
        room.startGame(alice);
        room.placeBet(alice, 10);

        room.leave(bob);

        assertEquals(RoomState.PLAYING, room.state());
        assertEquals(List.of("alice"),
                room.snapshotFor(alice).seats().stream().map(SeatView::username).toList());
    }

    // ---- host, kick and leaving ----

    @Test
    void onlyTheHostCanStartAndKick() {
        FakeConn alice = player("alice", 1000), bob = player("bob", 1000), carol = player("carol", 1000);
        Room room = room(false, alice, shoe("2C"));
        room.join(bob);
        room.join(carol);

        assertError(ErrorCode.NOT_HOST, () -> room.startGame(bob));
        assertError(ErrorCode.NOT_HOST, () -> room.kick(bob, "carol"));
        assertError(ErrorCode.ACTION_NOT_ALLOWED, () -> room.kick(alice, "alice"));
        assertError(ErrorCode.ACTION_NOT_ALLOWED, () -> room.kick(alice, "nobody"));

        room.kick(alice, "carol");

        assertEquals(1, carol.of(MessageType.KICKED).size());
        assertTrue(carol.leftRoom);
        assertEquals(List.of("alice", "bob"),
                alice.last(MessageType.ROOM_UPDATE, Payloads.RoomUpdate.class).players());
    }

    @Test
    void hostLeavingPassesHostAndTheLastPlayerLeavingClosesTheRoom() {
        FakeConn alice = player("alice", 1000), bob = player("bob", 1000);
        Room room = room(false, alice, shoe("2C"));
        room.join(bob);

        room.leave(alice);
        assertEquals("bob", room.hostUsername());
        assertEquals("bob", bob.last(MessageType.ROOM_UPDATE, Payloads.RoomUpdate.class).host());
        assertNull(emptied.get());

        room.leave(bob);
        assertTrue(room.isEmpty());
        assertEquals("ABC234", emptied.get());
        assertError(ErrorCode.ROOM_NOT_FOUND, () -> room.join(player("carol", 1000)));
    }

    @Test
    void leavingASoloRoomMidHandSettlesTheBetAndClosesTheRoom() {
        FakeConn alice = player("alice", 1000);
        // alice 10+6 = 16 stands when she leaves; dealer 9+7 = 16 hits 2 = 18 and wins
        Room room = room(true, alice, shoe("10S", "9H", "6D", "7C", "2C"));
        room.startGame(alice);
        room.placeBet(alice, 100);

        room.leave(alice);

        assertEquals(900, balance(alice));
        assertEquals(1, historyOf(alice).size());
        assertEquals("ABC234", emptied.get());
        assertEquals(0, timer.pendingCount());
    }
}
