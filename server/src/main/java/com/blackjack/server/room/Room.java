package com.blackjack.server.room;

// engine
import com.blackjack.engine.card.Card;
import com.blackjack.engine.card.Shoe;
import com.blackjack.engine.game.HandResult;
import com.blackjack.engine.game.PlayerSeat;
import com.blackjack.engine.game.Round;
import com.blackjack.engine.game.RoundPhase;
import com.blackjack.engine.hand.Hand;
import com.blackjack.engine.rules.Action;
import com.blackjack.engine.rules.Outcome;
import com.blackjack.engine.rules.RuleBook;

// protocol
import com.blackjack.protocol.ErrorCode;
import com.blackjack.protocol.HandView;
import com.blackjack.protocol.Message;
import com.blackjack.protocol.MessageType;
import com.blackjack.protocol.Payloads;
import com.blackjack.protocol.SeatView;
import com.blackjack.protocol.TableSnapshot;

// server
import com.blackjack.server.RequestException;
import com.blackjack.server.db.ChipLedger;

// java
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * A shared table of up to 4 players with its own lock. See implement-instruction.md section 9.4.
 */
public class Room {

    public static final int NUM_DECKS = 6;
    public static final int MAX_SEATS = 4;
    public static final int TURN_SECONDS = 30;   // multiplayer only
    public static final int BET_SECONDS = 20;    // multiplayer only
    private static final int SETTLE_ATTEMPTS = 3;

    private static final Logger LOG = Logger.getLogger(Room.class.getName());

    // fields
    private final ReentrantLock lock = new ReentrantLock();
    private final String code;
    private final boolean solo;
    private final int maxSeats;                   // 1 or 4
    private final ChipLedger ledger;
    private final TurnTimer timer;
    private final Shoe shoe;
    private final Consumer<String> onEmpty;       // RoomManager::removeIfEmpty; called from the outbox, never under the lock
    private final List<PlayerConnection> players = new ArrayList<>();   // seat order
    private final Set<String> disconnected = new HashSet<>();           // left or dropped mid-round; removed after settlement
    private final List<String> roundPlayers = new ArrayList<>();        // who may bet this round
    private PlayerConnection host;
    private RoomState state;
    private Round round;
    private int roundNumber = 0;
    private long turnSeq = 0;
    private ScheduledFuture<?> turnTimeout, betTimeout;
    private long turnDeadline, betDeadline;
    private final Map<String, Long> chips = new HashMap<>();  // last known balance per username, for snapshots

    // constructors

    
    public Room(String code, boolean solo, PlayerConnection host, ChipLedger ledger, TurnTimer timer) {
        this(code, solo, host, ledger, timer, new Shoe(NUM_DECKS), c -> {});
    }

    /** Used by RoomManager (to learn when the room is empty) and by tests (to pass a fixed shoe). */
    Room(String code, boolean solo, PlayerConnection host, ChipLedger ledger, TurnTimer timer,
         Shoe shoe, Consumer<String> onEmpty) {
        this.code = Objects.requireNonNull(code, "code");
        this.solo = solo;
        this.maxSeats = solo ? 1 : MAX_SEATS;
        this.host = Objects.requireNonNull(host, "host");
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.timer = Objects.requireNonNull(timer, "timer");
        this.shoe = Objects.requireNonNull(shoe, "shoe");
        this.onEmpty = Objects.requireNonNull(onEmpty, "onEmpty");
        players.add(host);
        chips.put(host.username(), ledger.balance(host.accountId()));
        state = RoomState.WAITING;   // a solo room is started by RoomManager calling startGame
    }

    // ---- simple getters ----

    public String code() { return code; }
    public boolean isSolo() { return solo; }

    public String hostUsername() {
        lock.lock();
        try {
            return host == null ? null : host.username();
        } finally {
            lock.unlock();
        }
    }

    public RoomState state() {
        lock.lock();
        try {
            return state;
        } finally {
            lock.unlock();
        }
    }

    /** True when nobody is seated. RoomManager uses it to delete the room safely. */
    public boolean isEmpty() {
        lock.lock();
        try {
            return players.isEmpty();
        } finally {
            lock.unlock();
        }
    }

    // for tests
    long turnSeq() { lock.lock(); try { return turnSeq; } finally { lock.unlock(); } }
    int roundNumber() { lock.lock(); try { return roundNumber; } finally { lock.unlock(); } }

    // ---- public actions ----

    public void join(PlayerConnection p) {
        Objects.requireNonNull(p, "p");
        List<Runnable> outbox = new ArrayList<>();
        lock.lock();
        try {
            if (solo) {
                throw new RequestException(ErrorCode.ROOM_PRIVATE);
            }
            if (players.isEmpty()) {
                throw new RequestException(ErrorCode.ROOM_NOT_FOUND);   // closing; RoomManager is removing it
            }
            if (findPlayer(p.username()) != null) {
                throw new RequestException(ErrorCode.ALREADY_IN_ROOM);
            }
            if (!state.canJoin()) {
                throw new RequestException(ErrorCode.ROOM_IN_PROGRESS);
            }
            if (players.size() >= maxSeats) {
                throw new RequestException(ErrorCode.ROOM_FULL);
            }
            players.add(p);
            chips.put(p.username(), ledger.balance(p.accountId()));
            // joining during BETTING: they sit out this round and play from the next one
            queueRoomUpdate(outbox);
            queueBroadcast(outbox);
        } finally {
            lock.unlock();
        }
        run(outbox);
    }

    public void leave(PlayerConnection p) {
        Objects.requireNonNull(p, "p");
        List<Runnable> outbox = new ArrayList<>();
        lock.lock();
        try {
            removeOrDefer(p.username(), outbox);
        } finally {
            lock.unlock();
        }
        run(outbox);
    }

    public void kick(PlayerConnection by, String username) {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(username, "username");
        List<Runnable> outbox = new ArrayList<>();
        lock.lock();
        try {
            if (solo) {
                throw new RequestException(ErrorCode.ACTION_NOT_ALLOWED, "There is no one to kick in a solo room.");
            }
            if (!isHost(by)) {
                throw new RequestException(ErrorCode.NOT_HOST);
            }
            if (by.username().equals(username)) {
                throw new RequestException(ErrorCode.ACTION_NOT_ALLOWED, "You cannot kick yourself.");
            }
            PlayerConnection target = findPlayer(username);
            if (target == null || disconnected.contains(username)) {
                throw new RequestException(ErrorCode.ACTION_NOT_ALLOWED, "No player named " + username + " in this room.");
            }
            outbox.add(() -> {
                target.send(Message.of(MessageType.KICKED, new Payloads.Empty()));
                target.leftRoom();
            });
            removeOrDefer(username, outbox);
        } finally {
            lock.unlock();
        }
        run(outbox);
    }

    public void startGame(PlayerConnection by) {
        Objects.requireNonNull(by, "by");
        List<Runnable> outbox = new ArrayList<>();
        lock.lock();
        try {
            if (!isHost(by)) {
                throw new RequestException(ErrorCode.NOT_HOST);
            }
            if (state != RoomState.WAITING) {
                throw new RequestException(ErrorCode.WRONG_PHASE, "The game has already started.");
            }
            startBetting(outbox);
        } finally {
            lock.unlock();
        }
        run(outbox);
    }

    public void placeBet(PlayerConnection p, long amount) {
        Objects.requireNonNull(p, "p");
        List<Runnable> outbox = new ArrayList<>();
        lock.lock();
        try {
            String name = p.username();
            if (state != RoomState.BETTING) {
                throw new RequestException(ErrorCode.WRONG_PHASE, "Bets are not open right now.");
            }
            if (!roundPlayers.contains(name) || disconnected.contains(name)) {
                throw new RequestException(ErrorCode.ACTION_NOT_ALLOWED, "You are sitting out this round.");
            }
            if (round.hasBet(name)) {
                throw new RequestException(ErrorCode.ACTION_NOT_ALLOWED, "You have already placed a bet.");
            }
            if (!RuleBook.isValidBet(amount)) {
                throw new RequestException(ErrorCode.INVALID_BET);
            }

            // take the chips first (throws INSUFFICIENT_CHIPS), then record the bet
            long balance = ledger.placeBet(p.accountId(), amount);
            try {
                round.placeBet(name, amount);
            } catch (RuntimeException e) {
                chips.put(name, ledger.credit(p.accountId(), amount));   // refund, so no chips are lost
                throw e;
            }
            chips.put(name, balance);
            outbox.add(() -> p.send(Message.of(MessageType.BALANCE, new Payloads.Balance(balance))));

            if (allBetsIn()) {
                dealAndPlay(outbox);
            } else {
                queueBroadcast(outbox);
            }
        } finally {
            lock.unlock();
        }
        run(outbox);
    }

    public void handleAction(PlayerConnection p, Action action) {
        Objects.requireNonNull(p, "p");
        Objects.requireNonNull(action, "action");
        List<Runnable> outbox = new ArrayList<>();
        lock.lock();
        try {
            String name = p.username();
            if (state != RoomState.PLAYING) {
                throw new RequestException(ErrorCode.WRONG_PHASE, "It is not time to play a hand.");
            }
            if (!name.equals(round.currentPlayerId())) {
                throw new RequestException(ErrorCode.NOT_YOUR_TURN);
            }

            if (action == Action.DOUBLE_DOWN || action == Action.SPLIT) {
                // check the rules before taking any chips
                if (!round.legalActions(name).contains(action)) {
                    throw new RequestException(ErrorCode.ACTION_NOT_ALLOWED);
                }
                long extra = round.currentHand().bet();
                long balance = ledger.debit(p.accountId(), extra);   // throws INSUFFICIENT_CHIPS
                try {
                    round.apply(name, action);
                } catch (RuntimeException e) {
                    chips.put(name, ledger.credit(p.accountId(), extra));   // refund
                    throw e;
                }
                chips.put(name, balance);
                outbox.add(() -> p.send(Message.of(MessageType.BALANCE, new Payloads.Balance(balance))));
            } else {
                round.apply(name, action);   // IllegalActionException carries its own error code
            }
            afterTurnChange(outbox);
        } finally {
            lock.unlock();
        }
        run(outbox);
    }

    public void onDisconnect(PlayerConnection p) {
        Objects.requireNonNull(p, "p");
        List<Runnable> outbox = new ArrayList<>();
        lock.lock();
        try {
            removeOrDefer(p.username(), outbox);
        } finally {
            lock.unlock();
        }
        run(outbox);
    }

    public TableSnapshot snapshotFor(PlayerConnection viewer) {
        Objects.requireNonNull(viewer, "viewer");
        lock.lock();
        try {
            return buildSnapshot(viewer.username());
        } finally {
            lock.unlock();
        }
    }

    // ---- private state machine (always called with the lock held) ----

    private void startBetting(List<Runnable> outbox) {
        TurnTimer.cancel(betTimeout);
        TurnTimer.cancel(turnTimeout);
        betTimeout = turnTimeout = null;
        turnDeadline = 0;

        roundNumber++;
        roundPlayers.clear();
        for (PlayerConnection p : players) {
            if (!disconnected.contains(p.username())
                    && chips.getOrDefault(p.username(), 0L) >= RuleBook.MIN_BET) {
                roundPlayers.add(p.username());
            }
        }
        round = new Round(shoe, roundPlayers);
        state = RoomState.BETTING;

        // if nobody can afford the minimum bet we stay in BETTING; the client shows "Not enough chips"
        if (!solo && !roundPlayers.isEmpty()) {
            betDeadline = System.currentTimeMillis() + BET_SECONDS * 1000L;
            int forRound = roundNumber;
            betTimeout = timer.schedule(() -> onBetTimeout(forRound), BET_SECONDS);
        } else {
            betDeadline = 0;
        }
        queueRoomUpdate(outbox);
        queueBroadcast(outbox);
    }

    /** Package-private so tests can fire it without waiting. */
    void onBetTimeout(int forRound) {
        List<Runnable> outbox = new ArrayList<>();
        lock.lock();
        try {
            if (state != RoomState.BETTING || forRound != roundNumber) {
                return;   // stale timer
            }
            betTimeout = null;
            betDeadline = 0;
            if (round.hasAnyBet()) {
                dealAndPlay(outbox);
            } else {
                state = RoomState.WAITING;   // nobody bet: back to the lobby until the host starts again
                queueRoomUpdate(outbox);
                queueBroadcast(outbox);
            }
        } finally {
            lock.unlock();
        }
        run(outbox);
    }

    private void dealAndPlay(List<Runnable> outbox) {
        TurnTimer.cancel(betTimeout);
        betTimeout = null;
        betDeadline = 0;
        round.deal();
        state = RoomState.PLAYING;
        afterTurnChange(outbox);
    }

    private void afterTurnChange(List<Runnable> outbox) {
        while (true) {
            turnSeq++;
            TurnTimer.cancel(turnTimeout);
            turnTimeout = null;
            turnDeadline = 0;

            if (round.isPlayerTurnsOver()) {
                finishRound(outbox);
                return;
            }
            String current = round.currentPlayerId();
            if (!disconnected.contains(current)) {
                break;
            }
            round.forceStand(current);   // a player who left can't act; skip them
        }

        String current = round.currentPlayerId();
        if (!solo) {
            long seq = turnSeq;
            turnDeadline = System.currentTimeMillis() + TURN_SECONDS * 1000L;
            turnTimeout = timer.schedule(() -> onTurnTimeout(seq), TURN_SECONDS);

            PlayerConnection conn = findPlayer(current);
            Payloads.YourTurn yourTurn = new Payloads.YourTurn(turnDeadline, affordableActions(current));
            outbox.add(() -> conn.send(Message.of(MessageType.YOUR_TURN, yourTurn)));
        }
        queueBroadcast(outbox);
    }

    /** Package-private so tests can fire it without waiting. */
    void onTurnTimeout(long seq) {
        List<Runnable> outbox = new ArrayList<>();
        lock.lock();
        try {
            if (state != RoomState.PLAYING || seq != turnSeq) {
                return;   // stale timer: the turn already moved on
            }
            round.forceStand(round.currentPlayerId());
            afterTurnChange(outbox);
        } finally {
            lock.unlock();
        }
        run(outbox);
    }

    private void finishRound(List<Runnable> outbox) {
        state = RoomState.DEALER_TURN;
        round.playDealer();
        queueBroadcast(outbox);   // everyone sees the dealer's cards

        state = RoomState.SETTLEMENT;
        List<HandResult> results = round.settle();
        settleChips(results, outbox);

        Payloads.RoundResult summary = new Payloads.RoundResult(results.stream()
                .map(r -> new Payloads.ResultLine(r.playerId(), r.handIndex(), r.bet(), r.outcome(), r.netChange()))
                .toList());
        for (PlayerConnection p : players) {
            if (!disconnected.contains(p.username())) {
                long balance = chips.getOrDefault(p.username(), 0L);
                outbox.add(() -> {
                    p.send(Message.of(MessageType.ROUND_RESULT, summary));
                    p.send(Message.of(MessageType.BALANCE, new Payloads.Balance(balance)));
                });
            }
        }

        // players who left or dropped during the round go now
        players.removeIf(p -> disconnected.contains(p.username()));
        disconnected.forEach(chips::remove);
        disconnected.clear();
        reassignHostIfNeeded();

        if (shoe.needsReshuffle()) {
            shoe.reshuffle();
        }

        if (players.isEmpty()) {
            closeRoom(outbox);
        } else {
            startBetting(outbox);
        }
    }

    /** Pays out through the ledger, retrying a few times; on failure the chips stay as they were. */
    private void settleChips(List<HandResult> results, List<Runnable> outbox) {
        Map<String, Long> accountIds = new HashMap<>();
        for (PlayerConnection p : players) {
            accountIds.put(p.username(), p.accountId());
        }
        List<ChipLedger.SettledHand> hands = new ArrayList<>();
        for (HandResult r : results) {
            Long id = accountIds.get(r.playerId());
            if (id != null) {
                hands.add(new ChipLedger.SettledHand(id, r));
            }
        }
        if (hands.isEmpty()) {
            return;
        }

        String roundId = UUID.randomUUID().toString().replace("-", "");   // 32 chars, fits round_id
        RuntimeException last = null;
        for (int attempt = 1; attempt <= SETTLE_ATTEMPTS; attempt++) {
            try {
                Map<Long, Long> balances = ledger.settle(code, roundId, hands);
                for (PlayerConnection p : players) {
                    Long balance = balances.get(p.accountId());
                    if (balance != null) {
                        chips.put(p.username(), balance);
                    }
                }
                return;
            } catch (RuntimeException e) {
                last = e;
                LOG.log(Level.WARNING, "Settle attempt " + attempt + " failed in room " + code, e);
            }
        }
        LOG.log(Level.SEVERE, "Could not settle round in room " + code + "; payouts were not made", last);
        Message error = Message.of(MessageType.ERROR,
                new Payloads.Error(ErrorCode.SERVER_ERROR, "Could not pay out this round. Please contact support."));
        for (PlayerConnection p : players) {
            if (!disconnected.contains(p.username())) {
                outbox.add(() -> p.send(error));
            }
        }
    }

    // ---- leaving ----

    /**
     * Leave, kick and disconnect all end here. A player with chips on the table keeps their
     * seat (shown as disconnected) until the round settles; anyone else is removed now.
     */
    private void removeOrDefer(String username, List<Runnable> outbox) {
        PlayerConnection target = findPlayer(username);
        if (target == null || disconnected.contains(username)) {
            return;
        }
        boolean hasChipsOnTable = round != null && round.hasBet(username)
                && (state == RoomState.BETTING || state == RoomState.PLAYING);

        if (hasChipsOnTable) {
            disconnected.add(username);
            reassignHostIfNeeded();
            boolean wasTheirTurn = state == RoomState.PLAYING && username.equals(round.currentPlayerId());
            round.forceStand(username);
            if (wasTheirTurn) {
                afterTurnChange(outbox);
                return;
            }
        } else {
            players.remove(target);
            chips.remove(username);
            roundPlayers.remove(username);
            if (players.isEmpty()) {
                closeRoom(outbox);
                return;
            }
            reassignHostIfNeeded();
        }

        if (state == RoomState.BETTING && round.hasAnyBet() && allBetsIn()) {
            dealAndPlay(outbox);   // the last player we were waiting for has gone
            return;
        }
        queueRoomUpdate(outbox);
        queueBroadcast(outbox);
    }

    private void closeRoom(List<Runnable> outbox) {
        TurnTimer.cancel(betTimeout);
        TurnTimer.cancel(turnTimeout);
        betTimeout = turnTimeout = null;
        turnSeq++;
        host = null;
        state = RoomState.WAITING;
        outbox.add(() -> onEmpty.accept(code));   // after unlocking: Room never calls RoomManager under its lock
    }

    private void reassignHostIfNeeded() {
        if (host != null && findPlayer(host.username()) != null && !disconnected.contains(host.username())) {
            return;
        }
        host = players.stream()
                .filter(p -> !disconnected.contains(p.username()))
                .findFirst()
                .orElse(players.isEmpty() ? null : players.get(0));
    }

    // ---- messages ----

    private void queueBroadcast(List<Runnable> outbox) {
        for (PlayerConnection viewer : players) {
            if (!disconnected.contains(viewer.username())) {
                TableSnapshot snap = buildSnapshot(viewer.username());
                outbox.add(() -> viewer.send(Message.of(MessageType.TABLE_STATE, snap)));
            }
        }
    }

    private void queueRoomUpdate(List<Runnable> outbox) {
        List<String> names = players.stream().map(PlayerConnection::username).toList();
        Message msg = Message.of(MessageType.ROOM_UPDATE, new Payloads.RoomUpdate(
                code, host == null ? null : host.username(), names, state.name()));
        for (PlayerConnection p : players) {
            if (!disconnected.contains(p.username())) {
                outbox.add(() -> p.send(msg));
            }
        }
    }

    private TableSnapshot buildSnapshot(String viewer) {
        List<String> dealerCards = new ArrayList<>();
        Integer dealerValue = null;
        Hand dealer = round == null ? null : round.dealerHand();
        if (dealer != null) {
            boolean hidden = round.isHoleCardHidden();
            List<Card> cards = dealer.cards();
            for (int i = 0; i < cards.size(); i++) {
                dealerCards.add(hidden && i == 1 ? null : cards.get(i).label());
            }
            dealerValue = hidden ? null : dealer.bestValue();
        }

        String current = state == RoomState.PLAYING ? round.currentPlayerId() : null;
        List<SeatView> seats = new ArrayList<>();
        for (PlayerConnection p : players) {
            String name = p.username();
            PlayerSeat seat = round == null ? null : round.seat(name);
            boolean isTurn = name.equals(current);
            seats.add(new SeatView(
                    name,
                    chips.getOrDefault(name, 0L),
                    host != null && name.equals(host.username()),
                    !disconnected.contains(name),
                    isSittingOut(name, seat),
                    seat == null ? List.of() : handViews(name, seat),
                    seat == null ? 0 : seat.activeIndex(),
                    isTurn,
                    isTurn && name.equals(viewer) ? affordableActions(name) : Set.of()));
        }

        // Round.playDealer() already moves the round on to SETTLEMENT, but the snapshot sent
        // while the dealer's cards are being shown should say it's the dealer's turn.
        RoundPhase phase = round == null ? null
                : state == RoomState.DEALER_TURN ? RoundPhase.DEALER_TURN
                : round.phase();
        return new TableSnapshot(code, solo, state.name(), phase,
                dealerCards, dealerValue, seats, current,
                turnDeadline, state == RoomState.BETTING ? betDeadline : 0,
                RuleBook.MIN_BET, RuleBook.MAX_BET);
    }

    /**
     * Sitting out = not playing this round. While betting, everyone in roundPlayers can still
     * bet (they get a seat only once they do). After the deal, only players with a seat play.
     */
    private boolean isSittingOut(String name, PlayerSeat seat) {
        if (round == null) {
            return true;
        }
        if (state == RoomState.BETTING) {
            return !roundPlayers.contains(name) || disconnected.contains(name);
        }
        return seat == null;
    }

    private List<HandView> handViews(String name, PlayerSeat seat) {
        Map<Integer, Outcome> outcomes = new HashMap<>();
        for (HandResult r : round.results()) {
            if (r.playerId().equals(name)) {
                outcomes.put(r.handIndex(), r.outcome());
            }
        }
        List<HandView> views = new ArrayList<>();
        List<Hand> hands = seat.hands();
        for (int i = 0; i < hands.size(); i++) {
            Hand h = hands.get(i);
            views.add(new HandView(h.cards().stream().map(Card::label).toList(),
                    h.bestValue(), h.isSoft(), h.bet(), h.status(), outcomes.get(i)));
        }
        return views;
    }

    /** Legal actions, minus double and split when the player can't cover the extra bet. */
    private Set<Action> affordableActions(String name) {
        Set<Action> legal = round.legalActions(name);
        if (legal.isEmpty()) {
            return Set.of();
        }
        Set<Action> actions = EnumSet.copyOf(legal);
        if (chips.getOrDefault(name, 0L) < round.currentHand().bet()) {
            actions.remove(Action.DOUBLE_DOWN);
            actions.remove(Action.SPLIT);
        }
        return actions;
    }

    // ---- small helpers ----

    /** Every player still here who may bet this round has bet. */
    private boolean allBetsIn() {
        for (String name : roundPlayers) {
            if (!disconnected.contains(name) && !round.hasBet(name)) {
                return false;
            }
        }
        return round.hasAnyBet();
    }

    private boolean isHost(PlayerConnection p) {
        return host != null && host.username().equals(p.username());
    }

    private PlayerConnection findPlayer(String username) {
        for (PlayerConnection p : players) {
            if (p.username().equals(username)) {
                return p;
            }
        }
        return null;
    }

    private static void run(List<Runnable> outbox) {
        for (Runnable r : outbox) {
            try {
                r.run();
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "Sending a room message failed", e);
            }
        }
    }
}
