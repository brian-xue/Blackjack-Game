package com.blackjack.server.room;

import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.engine.card.Shoe;
import com.blackjack.protocol.ErrorCode;
import com.blackjack.protocol.Message;
import com.blackjack.server.RequestException;
import com.blackjack.server.db.AccountDao;
import com.blackjack.server.db.ChipLedger;
import com.blackjack.server.db.Database;
import com.blackjack.server.db.HandHistoryDao;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Tests for creating, finding and removing rooms. */
public class RoomManagerTest {

    private Database db;
    private AccountDao accounts;
    private ChipLedger ledger;
    private TurnTimer timer;
    private RoomManager manager;

    @BeforeEach
    void setUp() {
        db = new Database("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        db.init();
        accounts = new AccountDao();
        ledger = new ChipLedger(db, accounts, new HandHistoryDao());
        timer = new TurnTimer();
        manager = new RoomManager(ledger, timer);
    }

    @AfterEach
    void tearDown() {
        timer.shutdown();
        db.close();
    }

    private PlayerConnection player(String name) {
        long id = db.inTransaction(c -> accounts.insert(c, name, "hash", 1000)).id();
        return new PlayerConnection() {
            @Override public long accountId() { return id; }
            @Override public String username() { return name; }
            @Override public void send(Message m) { }
            @Override public boolean isOpen() { return true; }
        };
    }

    private static void assertError(ErrorCode expected, Executable call) {
        RequestException e = assertThrows(RequestException.class, call);
        assertEquals(expected, e.code());
    }

    @Test
    void createRoomGivesAWaitingRoomWithASixCharacterCode() {
        Room room = manager.createRoom(player("alice"));

        assertFalse(room.isSolo());
        assertEquals("alice", room.hostUsername());
        assertEquals(RoomState.WAITING, room.state());
        assertTrue(room.code().matches("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}"), room.code());
        assertSame(room, manager.find(room.code()));
    }

    @Test
    void soloRoomIsAlreadyBettingAndCannotBeJoined() {
        Room room = manager.createSoloRoom(player("alice"));

        assertTrue(room.isSolo());
        assertEquals(RoomState.BETTING, room.state());
        assertError(ErrorCode.ROOM_PRIVATE, () -> manager.join(room.code(), player("bob")));
    }

    @Test
    void joinFindsTheRoomByCode() {
        Room room = manager.createRoom(player("alice"));
        Room joined = manager.join(room.code(), player("bob"));

        assertSame(room, joined);
        assertEquals(2, room.snapshotFor(player("carol")).seats().size());
    }

    @Test
    void unknownOrMissingCodeIsRoomNotFound() {
        assertError(ErrorCode.ROOM_NOT_FOUND, () -> manager.join("ZZZZZZ", player("alice")));
        assertError(ErrorCode.ROOM_NOT_FOUND, () -> manager.join(null, player("bob")));
    }

    @Test
    void codeCollisionsPickAnotherCode() {
        Iterator<String> codes = List.of("AAAAAA", "AAAAAA", "AAAAAA", "BBBBBB").iterator();
        RoomManager fixed = new RoomManager(ledger, timer, codes::next, () -> new Shoe(Room.NUM_DECKS));

        Room first = fixed.createRoom(player("alice"));
        Room second = fixed.createRoom(player("bob"));

        assertEquals("AAAAAA", first.code());
        assertEquals("BBBBBB", second.code());
        assertEquals(2, fixed.roomCount());
    }

    @Test
    void manyRoomsCreatedAtOnceAllGetDifferentCodes() throws Exception {
        int n = 50;
        List<PlayerConnection> hosts = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            hosts.add(player("host" + i));
        }
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Room>> futures = hosts.stream().map(h -> pool.submit(() -> {
                go.await();
                return manager.createRoom(h);
            })).toList();
            go.countDown();

            Set<String> codes = Collections.synchronizedSet(new HashSet<>());
            for (Future<Room> f : futures) {
                codes.add(f.get(5, TimeUnit.SECONDS).code());
            }
            assertEquals(n, codes.size());
            assertEquals(n, manager.roomCount());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void roomIsRemovedWhenItsLastPlayerLeaves() {
        PlayerConnection alice = player("alice"), bob = player("bob");
        Room room = manager.createRoom(alice);
        manager.join(room.code(), bob);

        room.leave(alice);
        assertEquals(1, manager.roomCount());

        room.leave(bob);   // the room tells the manager from its outbox
        assertEquals(0, manager.roomCount());
        assertError(ErrorCode.ROOM_NOT_FOUND, () -> manager.join(room.code(), player("carol")));
    }

    @Test
    void removeIfEmptyKeepsARoomThatStillHasPlayers() {
        Room room = manager.createRoom(player("alice"));

        manager.removeIfEmpty(room.code());
        manager.removeIfEmpty("NOSUCH");   // unknown codes are ignored

        assertEquals(1, manager.roomCount());
    }

    @Test
    void closeAllForgetsEveryRoom() {
        manager.createRoom(player("alice"));
        manager.createSoloRoom(player("bob"));

        manager.closeAll();

        assertEquals(0, manager.roomCount());
    }
}
