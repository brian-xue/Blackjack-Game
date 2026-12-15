package com.blackjack.client.controller;

import com.blackjack.engine.rules.Action;
import com.blackjack.protocol.ErrorCode;
import com.blackjack.protocol.Message;
import com.blackjack.protocol.MessageType;
import com.blackjack.protocol.Payloads;
import com.blackjack.protocol.TableSnapshot;

import com.blackjack.client.net.ServerConnection;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeoutException;
import javax.swing.SwingUtilities;

/**
 * Single controller for solo and multiplayer.
 Screens: login → lobby → (waiting room →) table. A solo room goes straight to the table.
 */
public class GameController {

    public interface GameView {
        void showLogin();
        void showLobby(String username, long chips);
        void showWaitingRoom(Payloads.RoomUpdate room, boolean isHost);
        void showTable();
        void render(TableSnapshot snapshot);
        void showRoundResult(Payloads.RoundResult result);
        void updateBalance(long chips);
        void showError(String text);
    }

    /** Which screen the view is showing. */
    public enum Screen { LOGIN, LOBBY, WAITING, TABLE }

    public static final String DEFAULT_HOST = "localhost";
    public static final int DEFAULT_PORT = 5050;
    private static final String WAITING_STATE = "WAITING"; // RoomState.WAITING on the server

    private final ServerConnection conn;
    private final GameView view;
    private final String host;
    private final int port;
    private final Executor ui;          // runs on the EDT
    private final Executor background;  // for connecting, which blocks

    private Screen screen = Screen.LOGIN;
    private String username;
    private long chips;
    private String roomCode;            // null when not in a room
    private boolean solo;
    private boolean roomRequestPending; // create/join/solo sent, ROOM_JOINED not back yet
    private Payloads.RoomUpdate lastRoomUpdate;
    private TableSnapshot lastSnapshot;

    public GameController(ServerConnection conn, GameView view) {
        this(conn, view, DEFAULT_HOST, DEFAULT_PORT);
    }

    public GameController(ServerConnection conn, GameView view, String host, int port) {
        this(conn, view, host, port, SwingUtilities::invokeLater, GameController::runInNewThread);
    }

    /**
     * For views that don't use Swing (the console client, tests): {@code ui} is the one thread
     * that runs all controller and view work, {@code background} runs the blocking connect.
     */
    public GameController(ServerConnection conn, GameView view, String host, int port,
                          Executor ui, Executor background) {
        this.conn = conn;
        this.view = view;
        this.host = host;
        this.port = port;
        this.ui = ui;
        this.background = background;
        conn.setListener(m -> ui.execute(() -> onPush(m)));
        conn.setOnDisconnect(() -> ui.execute(this::onDisconnect));
    }

    //  requests with a reply

    public void login(String user, char[] pw) {
        sendCredentials(MessageType.LOGIN, user, pw);
    }

    public void register(String user, char[] pw) {
        sendCredentials(MessageType.REGISTER, user, pw);
    }

    public void startSolo() {
        roomRequest(MessageType.CREATE_SOLO, new Payloads.Empty());
    }

    public void createRoom() {
        roomRequest(MessageType.CREATE_ROOM, new Payloads.Empty());
    }

    public void joinRoom(String code) {
        String clean = code == null ? "" : code.trim().toUpperCase();
        if (clean.isEmpty()) {
            view.showError("Enter a room code.");
            return;
        }
        roomRequest(MessageType.JOIN_ROOM, new Payloads.JoinRoom(clean));
    }

    //  fire-and-forget

    public void startGame() {
        sendIfInRoom(MessageType.START_GAME, new Payloads.Empty());
    }

    public void kick(String user) {
        sendIfInRoom(MessageType.KICK_PLAYER, new Payloads.Kick(user));
    }

    public void placeBet(long amount) {
        sendIfInRoom(MessageType.PLACE_BET, new Payloads.Bet(amount));
    }

    public void act(Action action) {
        sendIfInRoom(MessageType.ACTION, new Payloads.ActionRequest(action));
    }

    /** Leaves the room and goes back to the lobby. The server sends no reply to LEAVE_ROOM. */
    public void leaveRoom() {
        if (roomCode == null && !roomRequestPending) {
            return;
        }
        trySend(MessageType.LEAVE_ROOM, new Payloads.Empty());
        forgetRoom();
        if (username != null) {
            screen = Screen.LOBBY;
            view.showLobby(username, chips);
        }
    }

    public void shutdown() {
        if (roomCode != null || roomRequestPending) {
            trySend(MessageType.LEAVE_ROOM, new Payloads.Empty());
        }
        forgetRoom();
        conn.close();
    }

    // getters 

    public Screen screen()                 { return screen; }
    public String username()               { return username; }
    public long chips()                    { return chips; }
    public String roomCode()               { return roomCode; }
    public boolean isSolo()                { return solo; }
    public TableSnapshot lastSnapshot()    { return lastSnapshot; }

    public boolean isHost() {
        return lastRoomUpdate != null && username != null && username.equals(lastRoomUpdate.host());
    }

    //  sending

    private void sendCredentials(MessageType type, String user, char[] pw) {
        String name = user == null ? "" : user.trim();
        String password = pw == null ? "" : new String(pw);
        if (pw != null) {
            Arrays.fill(pw, '\0'); 
        }
        background.execute(() -> {
            if (!conn.isConnected()) {
                try {
                    conn.connect(host, port);
                } catch (IOException | RuntimeException e) {
                    ui.execute(() -> view.showError(
                            "Cannot connect to the server at " + host + ":" + port + "."));
                    return;
                }
            }
            conn.request(type, new Payloads.Credentials(name, password))
                .whenComplete((reply, err) -> ui.execute(() -> onReply(reply, err)));
        });
    }

    private void roomRequest(MessageType type, Object payload) {
        if (username == null) {
            view.showError("Please log in first.");
            return;
        }
        if (roomCode != null || roomRequestPending) {
            return; // already in (or joining) a room; the buttons should be disabled anyway
        }
        if (!conn.isConnected()) {
            view.showError("Not connected to the server.");
            return;
        }
        roomRequestPending = true;
        conn.request(type, payload)
            .whenComplete((reply, err) -> ui.execute(() -> onReply(reply, err)));
    }

    private void sendIfInRoom(MessageType type, Object payload) {
        if (roomCode == null) {
            view.showError("You are not in a room.");
            return;
        }
        if (!trySend(type, payload)) {
            view.showError("Not connected to the server.");
        }
    }

    private boolean trySend(MessageType type, Object payload) {
        try {
            conn.send(Message.of(type, payload));
            return true;
        } catch (IllegalStateException notConnected) {
            return false;
        }
    }

    //  replies (EDT)

    private void onReply(Message reply, Throwable err) {
        if (err != null) {
            roomRequestPending = false;
            Throwable cause = err instanceof CompletionException && err.getCause() != null
                    ? err.getCause() : err;
            if (cause instanceof TimeoutException) {
                view.showError("The server did not respond. Please try again.");
            } else if (conn.isConnected()) {
                view.showError("Request failed: " + cause.getMessage());
            }
            // otherwise the connection is gone and onDisconnect shows the message
            return;
        }
        switch (reply.type()) {
            case LOGIN_OK -> {
                Payloads.LoginOk ok = reply.payloadAs(Payloads.LoginOk.class);
                username = ok.username();
                chips = ok.chips();
                screen = Screen.LOBBY;
                view.showLobby(username, chips);
            }
            case ROOM_JOINED -> onRoomJoined(reply.payloadAs(Payloads.RoomJoined.class));
            case ERROR -> {
                roomRequestPending = false;
                showError(reply.payloadAs(Payloads.Error.class));
            }
            default -> onPush(reply); // not expected as a reply, but handle it like a push
        }
    }

    private void onRoomJoined(Payloads.RoomJoined joined) {
        roomRequestPending = false;
        roomCode = joined.code();
        solo = joined.solo();
        if (solo) {
            showTableIfNeeded(); 
            return;
        }
        if (screen == Screen.TABLE) {
            return; // joined during betting: the pushed TABLE_STATE already showed the table
        }
        // ROOM_UPDATE normally arrives before this reply; if not, show what we know.
        Payloads.RoomUpdate update = lastRoomUpdate != null && roomCode.equals(lastRoomUpdate.code())
                ? lastRoomUpdate
                : new Payloads.RoomUpdate(roomCode, joined.host(), List.of(username), WAITING_STATE);
        lastRoomUpdate = update;
        screen = Screen.WAITING;
        view.showWaitingRoom(update, isHost());
    }

    //  pushes (EDT)

    private void onPush(Message m) {
        switch (m.type()) {
            case TABLE_STATE -> onTableState(m.payloadAs(TableSnapshot.class));
            case ROOM_UPDATE -> onRoomUpdate(m.payloadAs(Payloads.RoomUpdate.class));
            case ROUND_RESULT -> {
                if (roomCode != null) {
                    view.showRoundResult(m.payloadAs(Payloads.RoundResult.class));
                }
            }
            case BALANCE -> {
                chips = m.payloadAs(Payloads.Balance.class).chips();
                view.updateBalance(chips);
            }
            case KICKED -> {
                forgetRoom();
                screen = Screen.LOBBY;
                view.showLobby(username, chips);
                view.showError("You were removed from the room.");
            }
            case ERROR -> showError(m.payloadAs(Payloads.Error.class));
            default -> { } // YOUR_TURN (TABLE_STATE already has the actions and deadline), PONG, ...
        }
    }

    private void onTableState(TableSnapshot s) {
        if (!acceptRoom(s.roomCode())) {
            return;
        }
        lastSnapshot = s;
        // In a multiplayer room that is still WAITING the players stay in the waiting room.
        if (!s.solo() && WAITING_STATE.equals(s.roomState())) {
            return;
        }
        showTableIfNeeded();
        view.render(s);
    }

    private void onRoomUpdate(Payloads.RoomUpdate u) {
        if (!acceptRoom(u.code())) {
            return;
        }
        lastRoomUpdate = u;
        // Show the waiting room while the room is WAITING: before the first round, and again
        // when a round ends and nobody bets. Once betting starts, TABLE_STATE moves to the table.
        if (!solo && WAITING_STATE.equals(u.state())) {
            screen = Screen.WAITING;
            view.showWaitingRoom(u, isHost());
        }
    }

    /**
     * Decides whether a pushed message belongs to our room. While a create/join is pending,
     * the server's ROOM_UPDATE and TABLE_STATE arrive before ROOM_JOINED, so we adopt their code.
     * After leaving, messages still in flight from the old room are dropped.
     */
    private boolean acceptRoom(String code) {
        if (code == null) {
            return false;
        }
        if (roomCode == null) {
            if (!roomRequestPending) {
                return false;
            }
            roomCode = code;
        }
        return roomCode.equals(code);
    }

    private void onDisconnect() {
        forgetRoom();
        username = null;
        chips = 0;
        screen = Screen.LOGIN;
        view.showLogin();
        view.showError("Lost connection to server.");
    }

    //  helpers

    private void showTableIfNeeded() {
        if (screen != Screen.TABLE) {
            screen = Screen.TABLE;
            view.showTable();
        }
    }

    private void forgetRoom() {
        roomCode = null;
        solo = false;
        roomRequestPending = false;
        lastRoomUpdate = null;
        lastSnapshot = null;
    }

    private void showError(Payloads.Error e) {
        ErrorCode code = e.code();
        String text = e.message() != null && !e.message().isBlank() ? e.message()
                : code != null ? code.defaultText()
                : "Something went wrong.";
        view.showError(text);
    }

    private static void runInNewThread(Runnable r) {
        Thread t = new Thread(r, "connect");
        t.setDaemon(true);
        t.start();
    }
}
