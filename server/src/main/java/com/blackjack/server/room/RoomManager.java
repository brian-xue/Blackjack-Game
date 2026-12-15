package com.blackjack.server.room;

import com.blackjack.engine.card.Shoe;
import com.blackjack.protocol.ErrorCode;
import com.blackjack.server.RequestException;
import com.blackjack.server.db.ChipLedger;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Thread-safe registry of rooms keyed by room code.
 */
public class RoomManager {

    private final ConcurrentHashMap<String, Room> rooms = new ConcurrentHashMap<>();
    private final ChipLedger ledger;
    private final TurnTimer timer;
    private final Supplier<String> codes;
    private final Supplier<Shoe> shoes;

    public RoomManager(ChipLedger ledger, TurnTimer timer) {
        this(ledger, timer, new RoomCodeGenerator()::next, () -> new Shoe(Room.NUM_DECKS));
    }

    // For tests: choose the room codes and the shoes.
    RoomManager(ChipLedger ledger, TurnTimer timer, Supplier<String> codes, Supplier<Shoe> shoes) {
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.timer = Objects.requireNonNull(timer, "timer");
        this.codes = Objects.requireNonNull(codes, "codes");
        this.shoes = Objects.requireNonNull(shoes, "shoes");
    }

    public Room createRoom(PlayerConnection host) {
        return register(false, host);
    }

    public Room createSoloRoom(PlayerConnection player) {
        Room room = register(true, player);
        room.startGame(player);
        return room;
    }

    /** Throws RequestException(ROOM_NOT_FOUND) if there is no room with that code. */
    public Room join(String code, PlayerConnection p) {
        Objects.requireNonNull(p, "p");
        Room room = code == null ? null : rooms.get(code);
        if (room == null) {
            throw new RequestException(ErrorCode.ROOM_NOT_FOUND);
        }
        room.join(p);   
        return room;
    }

    
    public void removeIfEmpty(String code) {
        rooms.computeIfPresent(code, (k, room) -> room.isEmpty() ? null : room);
    }

    // For shutdown: forget every room. Their timers stop when the TurnTimer shuts down. 
    public void closeAll() {
        rooms.clear();
    }

    public int roomCount() {
        return rooms.size();
    }

    // The room with this code, or null.
    Room find(String code) {
        return rooms.get(code);
    }

    // Picks a code no other room is using and registers the room under it.
    private Room register(boolean solo, PlayerConnection host) {
        Objects.requireNonNull(host, "host");
        while (true) {
            String code = codes.get();
            if (rooms.containsKey(code)) {
                continue;   
            }
            Room room = new Room(code, solo, host, ledger, timer, shoes.get(), this::removeIfEmpty);
            if (rooms.putIfAbsent(code, room) == null) {
                return room;
            }
        }
    }
}
