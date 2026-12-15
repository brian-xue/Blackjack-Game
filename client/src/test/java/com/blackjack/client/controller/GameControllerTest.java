package com.blackjack.client.controller;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.blackjack.client.net.JsonCodec;
import com.blackjack.client.net.ServerConnection;
import com.blackjack.engine.rules.Action;
import com.blackjack.engine.rules.Outcome;
import com.blackjack.protocol.ErrorCode;
import com.blackjack.protocol.Message;
import com.blackjack.protocol.MessageType;
import com.blackjack.protocol.Payloads;
import com.blackjack.engine.game.RoundPhase;
import com.blackjack.protocol.TableSnapshot;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tests GameController with a fake server (a ServerSocket the test scripts by hand) and a
 * recording view. A single-thread executor stands in for the Swing EDT, so the test can also
 * check that every view call happens on that one thread.
 */
class GameControllerTest {

    private static final String HOST = InetAddress.getLoopbackAddress().getHostAddress();

    private final JsonCodec codec = new JsonCodec();
    private ServerSocket serverSocket;
    private ExecutorService edt;
    private ServerConnection conn;
    private RecordingView view;
    private GameController controller;

    private Socket peer;
    private BufferedReader fromClient;
    private PrintWriter toClient;

    @BeforeEach
    void setUp() throws IOException {
        // 127.0.0.1, not "localhost": see ServerConnectionTest
        serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        edt = Executors.newSingleThreadExecutor(r -> new Thread(r, "fake-edt"));
        conn = new ServerConnection();
        view = new RecordingView();
        controller = new GameController(conn, view, HOST, serverSocket.getLocalPort(),
                edt, r -> new Thread(r, "connect").start());
    }

    @AfterEach
    void tearDown() throws Exception {
        conn.close();
        if (peer != null) {
            peer.close();
        }
        serverSocket.close();
        edt.shutdownNow();
    }

    // ================================================================== login

    @Test
    void loginConnectsFirstThenShowsTheLobby() throws Exception {
        char[] pw = "secret1".toCharArray();
        onEdt(() -> controller.login(" alice ", pw));
        acceptPeer();

        JsonObject sent = nextFromClient();
        assertEquals("LOGIN", sent.get("type").getAsString());
        assertEquals("alice", sent.getAsJsonObject("payload").get("username").getAsString());
        assertEquals("secret1", sent.getAsJsonObject("payload").get("password").getAsString());
        assertArrayEquals(new char[7], pw, "password array is cleared");

        reply(sent, MessageType.LOGIN_OK, new Payloads.LoginOk("alice", 1000));
        view.await("showLobby alice 1000");
        assertEquals(GameController.Screen.LOBBY, onEdt(controller::screen));
        assertEquals(1000L, onEdt(controller::chips));
    }

    @Test
    void registerSendsRegister() throws Exception {
        onEdt(() -> controller.register("bob", "secret1".toCharArray()));
        acceptPeer();
        JsonObject sent = nextFromClient();
        assertEquals("REGISTER", sent.get("type").getAsString());
        reply(sent, MessageType.LOGIN_OK, new Payloads.LoginOk("bob", 1000));
        view.await("showLobby bob 1000");
    }

    @Test
    void errorReplyShowsTheServersMessage() throws Exception {
        onEdt(() -> controller.login("alice", "nope".toCharArray()));
        acceptPeer();
        JsonObject sent = nextFromClient();
        reply(sent, MessageType.ERROR, new Payloads.Error(ErrorCode.BAD_CREDENTIALS, "Wrong username or password."));
        view.await("showError Wrong username or password.");
        assertEquals(GameController.Screen.LOGIN, onEdt(controller::screen));
    }

    @Test
    void errorWithoutAMessageFallsBackToTheCodesText() throws Exception {
        loggedIn();
        onEdt(controller::createRoom);
        JsonObject sent = nextFromClient();
        reply(sent, MessageType.ERROR, new Payloads.Error(ErrorCode.ALREADY_IN_ROOM, null));
        view.await("showError " + ErrorCode.ALREADY_IN_ROOM.defaultText());
    }

    @Test
    void cannotConnectShowsAnError() throws Exception {
        int port = serverSocket.getLocalPort();
        serverSocket.close(); // nothing listening any more
        onEdt(() -> controller.login("alice", "secret1".toCharArray()));
        view.await("showError Cannot connect to the server at " + HOST + ":" + port + ".");
        assertFalse(conn.isConnected());
    }

    // ================================================================== solo

    @Test
    void soloGoesStraightToTheTable() throws Exception {
        loggedIn();
        onEdt(controller::startSolo);
        JsonObject sent = nextFromClient();
        assertEquals("CREATE_SOLO", sent.get("type").getAsString());

        // the real server sends these two pushes before the ROOM_JOINED reply
        push(MessageType.ROOM_UPDATE, new Payloads.RoomUpdate("SOLO22", "alice", List.of("alice"), "BETTING"));
        push(MessageType.TABLE_STATE, snapshot("SOLO22", true, "BETTING", RoundPhase.BETTING));
        reply(sent, MessageType.ROOM_JOINED, new Payloads.RoomJoined("SOLO22", true, "alice"));

        view.await("render SOLO22 BETTING");
        settle();
        assertEquals(1, view.count("showTable"), "table shown once");
        assertEquals(0, view.countPrefix("showWaitingRoom"), "solo never shows the waiting room");
        assertEquals("SOLO22", onEdt(controller::roomCode));
        assertTrue(onEdt(controller::isSolo));
    }

    // ================================================================== multiplayer

    @Test
    void createRoomShowsTheWaitingRoomUntilTheGameStarts() throws Exception {
        loggedIn();
        onEdt(controller::createRoom);
        JsonObject sent = nextFromClient();
        assertEquals("CREATE_ROOM", sent.get("type").getAsString());

        push(MessageType.ROOM_UPDATE, new Payloads.RoomUpdate("ABC234", "alice", List.of("alice"), "WAITING"));
        push(MessageType.TABLE_STATE, snapshot("ABC234", false, "WAITING", RoundPhase.BETTING));
        reply(sent, MessageType.ROOM_JOINED, new Payloads.RoomJoined("ABC234", false, "alice"));
        view.await("showWaitingRoom ABC234 host=true");
        settle();
        assertEquals(0, view.count("showTable"), "a WAITING room stays in the waiting room");
        assertTrue(onEdt(controller::isHost));

        // someone joins
        push(MessageType.ROOM_UPDATE, new Payloads.RoomUpdate("ABC234", "alice", List.of("alice", "bob"), "WAITING"));
        view.await("showWaitingRoom ABC234 host=true players=2");

        // host starts: the server moves to BETTING
        onEdt(controller::startGame);
        assertEquals("START_GAME", nextFromClient().get("type").getAsString());
        push(MessageType.ROOM_UPDATE, new Payloads.RoomUpdate("ABC234", "alice", List.of("alice", "bob"), "BETTING"));
        push(MessageType.TABLE_STATE, snapshot("ABC234", false, "BETTING", RoundPhase.BETTING));
        view.await("render ABC234 BETTING");
        assertEquals(1, view.count("showTable"));
        assertEquals(GameController.Screen.TABLE, onEdt(controller::screen));
    }

    @Test
    void joinRoomCleansTheCodeAndShowsTheWaitingRoomAsGuest() throws Exception {
        loggedIn();
        onEdt(() -> controller.joinRoom("  abc234 "));
        JsonObject sent = nextFromClient();
        assertEquals("JOIN_ROOM", sent.get("type").getAsString());
        assertEquals("ABC234", sent.getAsJsonObject("payload").get("code").getAsString());

        push(MessageType.ROOM_UPDATE, new Payloads.RoomUpdate("ABC234", "bob", List.of("bob", "alice"), "WAITING"));
        reply(sent, MessageType.ROOM_JOINED, new Payloads.RoomJoined("ABC234", false, "bob"));
        view.await("showWaitingRoom ABC234 host=false players=2");
        assertFalse(onEdt(controller::isHost));
    }

    @Test
    void blankJoinCodeIsRefusedWithoutAsking() throws Exception {
        loggedIn();
        onEdt(() -> controller.joinRoom("   "));
        view.await("showError Enter a room code.");
        // nothing was sent: the next message the server sees is the CREATE_ROOM below
        onEdt(controller::createRoom);
        assertEquals("CREATE_ROOM", nextFromClient().get("type").getAsString());
    }

    @Test
    void joiningDuringBettingGoesToTheTable() throws Exception {
        loggedIn();
        onEdt(() -> controller.joinRoom("ABC234"));
        JsonObject sent = nextFromClient();
        push(MessageType.ROOM_UPDATE, new Payloads.RoomUpdate("ABC234", "bob", List.of("bob", "alice"), "BETTING"));
        push(MessageType.TABLE_STATE, snapshot("ABC234", false, "BETTING", RoundPhase.BETTING));
        reply(sent, MessageType.ROOM_JOINED, new Payloads.RoomJoined("ABC234", false, "bob"));
        view.await("render ABC234 BETTING");
        settle();
        assertEquals(0, view.countPrefix("showWaitingRoom"));
        assertEquals(GameController.Screen.TABLE, onEdt(controller::screen));
    }

    @Test
    void roomGoingBackToWaitingReturnsToTheWaitingRoom() throws Exception {
        inMultiplayerTable();
        push(MessageType.ROOM_UPDATE, new Payloads.RoomUpdate("ABC234", "alice", List.of("alice", "bob"), "WAITING"));
        view.await("showWaitingRoom ABC234 host=true players=2");
        assertEquals(GameController.Screen.WAITING, onEdt(controller::screen));
    }

    // ================================================================== during a round

    @Test
    void betsAndActionsAreSentAsMessages() throws Exception {
        inMultiplayerTable();
        onEdt(() -> controller.placeBet(20));
        JsonObject bet = nextFromClient();
        assertEquals("PLACE_BET", bet.get("type").getAsString());
        assertEquals(20, bet.getAsJsonObject("payload").get("amount").getAsLong());

        onEdt(() -> controller.act(Action.DOUBLE_DOWN));
        JsonObject act = nextFromClient();
        assertEquals("ACTION", act.get("type").getAsString());
        assertEquals("DOUBLE_DOWN", act.getAsJsonObject("payload").get("action").getAsString());

        onEdt(() -> controller.kick("bob"));
        JsonObject kick = nextFromClient();
        assertEquals("KICK_PLAYER", kick.get("type").getAsString());
        assertEquals("bob", kick.getAsJsonObject("payload").get("username").getAsString());
    }

    @Test
    void balanceRoundResultAndErrorPushesReachTheView() throws Exception {
        inMultiplayerTable();
        push(MessageType.BALANCE, new Payloads.Balance(980));
        view.await("updateBalance 980");
        assertEquals(980L, onEdt(controller::chips));

        push(MessageType.ROUND_RESULT, new Payloads.RoundResult(List.of(
                new Payloads.ResultLine("alice", 0, 20, Outcome.BLACKJACK, 30))));
        view.await("showRoundResult 1");

        push(MessageType.ERROR, new Payloads.Error(ErrorCode.NOT_YOUR_TURN, "It is not your turn."));
        view.await("showError It is not your turn.");
    }

    @Test
    void fireAndForgetOutsideARoomShowsAnError() throws Exception {
        loggedIn();
        onEdt(() -> controller.placeBet(20));
        view.await("showError You are not in a room.");
    }

    // ================================================================== leaving

    @Test
    void leaveRoomGoesToTheLobbyAndIgnoresLatePushes() throws Exception {
        inMultiplayerTable();
        onEdt(controller::leaveRoom);
        assertEquals("LEAVE_ROOM", nextFromClient().get("type").getAsString());
        view.await("showLobby alice 1000");
        assertNull(onEdt(controller::roomCode));

        int renders = view.countPrefix("render");
        push(MessageType.TABLE_STATE, snapshot("ABC234", false, "PLAYING", RoundPhase.PLAYER_TURNS));
        push(MessageType.BALANCE, new Payloads.Balance(990)); // sync point
        view.await("updateBalance 990");
        assertEquals(renders, view.countPrefix("render"), "stale table from the old room is ignored");
        assertEquals(GameController.Screen.LOBBY, onEdt(controller::screen));
    }

    @Test
    void kickedGoesToTheLobbyWithAMessage() throws Exception {
        inMultiplayerTable();
        push(MessageType.KICKED, new Payloads.Empty());
        view.await("showError You were removed from the room.");
        assertTrue(view.events().contains("showLobby alice 1000"));
        assertNull(onEdt(controller::roomCode));
    }

    @Test
    void shutdownLeavesTheRoomAndClosesTheConnection() throws Exception {
        inMultiplayerTable();
        onEdt(controller::shutdown);
        assertEquals("LEAVE_ROOM", nextFromClient().get("type").getAsString());
        assertNull(fromClient.readLine(), "connection closed");
        settle();
        assertEquals(0, view.count("showLogin"), "closing on purpose is not 'lost connection'");
    }

    @Test
    void lostConnectionGoesBackToLogin() throws Exception {
        inMultiplayerTable();
        peer.close();
        view.await("showError Lost connection to server.");
        assertTrue(view.events().contains("showLogin"));
        assertEquals(GameController.Screen.LOGIN, onEdt(controller::screen));
        assertNull(onEdt(controller::username));

        // logging in again reconnects
        onEdt(() -> controller.login("alice", "secret1".toCharArray()));
        acceptPeer();
        JsonObject sent = nextFromClient();
        reply(sent, MessageType.LOGIN_OK, new Payloads.LoginOk("alice", 1000));
        view.await("showLobby alice 1000", 2);
    }

    @Test
    void everyViewCallHappensOnTheEdt() throws Exception {
        inMultiplayerTable();
        push(MessageType.BALANCE, new Payloads.Balance(5));
        view.await("updateBalance 5");
        assertTrue(view.offEdtCalls.isEmpty(), "view called from: " + view.offEdtCalls);
    }

    // ================================================================== setup helpers

    private void loggedIn() throws Exception {
        onEdt(() -> controller.login("alice", "secret1".toCharArray()));
        acceptPeer();
        reply(nextFromClient(), MessageType.LOGIN_OK, new Payloads.LoginOk("alice", 1000));
        view.await("showLobby alice 1000");
    }

    private void inMultiplayerTable() throws Exception {
        loggedIn();
        onEdt(controller::createRoom);
        JsonObject sent = nextFromClient();
        push(MessageType.ROOM_UPDATE, new Payloads.RoomUpdate("ABC234", "alice", List.of("alice"), "WAITING"));
        reply(sent, MessageType.ROOM_JOINED, new Payloads.RoomJoined("ABC234", false, "alice"));
        push(MessageType.ROOM_UPDATE, new Payloads.RoomUpdate("ABC234", "alice", List.of("alice", "bob"), "BETTING"));
        push(MessageType.TABLE_STATE, snapshot("ABC234", false, "BETTING", RoundPhase.BETTING));
        view.await("render ABC234 BETTING");
    }

    private static TableSnapshot snapshot(String code, boolean solo, String roomState, RoundPhase phase) {
        return new TableSnapshot(code, solo, roomState, phase, List.of(), null, List.of(),
                null, 0, 0, 10, 500);
    }

    // ================================================================== fake server

    private void acceptPeer() throws IOException {
        serverSocket.setSoTimeout(3_000);
        peer = serverSocket.accept();
        peer.setSoTimeout(3_000);
        fromClient = new BufferedReader(new InputStreamReader(peer.getInputStream(), StandardCharsets.UTF_8));
        toClient = new PrintWriter(peer.getOutputStream(), true, StandardCharsets.UTF_8);
    }

    /** Next message from the client, skipping the automatic PINGs. */
    private JsonObject nextFromClient() throws IOException {
        while (true) {
            String line = fromClient.readLine();
            assertTrue(line != null, "client closed the connection");
            JsonObject o = JsonParser.parseString(line).getAsJsonObject();
            if (!"PING".equals(o.get("type").getAsString())) {
                return o;
            }
        }
    }

    private void reply(JsonObject request, MessageType type, Object payload) {
        toClient.println(codec.encode(new Message(type, request.get("requestId").getAsInt(), payload)));
    }

    private void push(MessageType type, Object payload) {
        toClient.println(codec.encode(Message.of(type, payload)));
    }

    // ================================================================== "EDT" helpers

    private void onEdt(Runnable r) throws Exception {
        edt.submit(r).get(3, TimeUnit.SECONDS);
    }

    private <T> T onEdt(Supplier<T> s) throws Exception {
        return edt.submit(s::get).get(3, TimeUnit.SECONDS);
    }

    /** Lets anything already queued on the EDT finish. */
    private void settle() throws Exception {
        Thread.sleep(100);
        onEdt(() -> { });
    }

    /** Records each view call as a short string. */
    private static final class RecordingView implements GameController.GameView {
        private final List<String> events = new CopyOnWriteArrayList<>();
        final List<String> offEdtCalls = new CopyOnWriteArrayList<>();

        private void record(String e) {
            if (!Thread.currentThread().getName().equals("fake-edt")) {
                offEdtCalls.add(e + " on " + Thread.currentThread().getName());
            }
            events.add(e);
        }

        @Override public void showLogin() { record("showLogin"); }
        @Override public void showLobby(String u, long c) { record("showLobby " + u + " " + c); }
        @Override public void showWaitingRoom(Payloads.RoomUpdate r, boolean isHost) {
            record("showWaitingRoom " + r.code() + " host=" + isHost);
            record("showWaitingRoom " + r.code() + " host=" + isHost + " players=" + r.players().size());
        }
        @Override public void showTable() { record("showTable"); }
        @Override public void render(TableSnapshot s) { record("render " + s.roomCode() + " " + s.roomState()); }
        @Override public void showRoundResult(Payloads.RoundResult r) { record("showRoundResult " + r.lines().size()); }
        @Override public void updateBalance(long c) { record("updateBalance " + c); }
        @Override public void showError(String text) { record("showError " + text); }

        List<String> events() {
            return events;
        }

        int count(String e) {
            return (int) events.stream().filter(e::equals).count();
        }

        int countPrefix(String p) {
            return (int) events.stream().filter(x -> x.startsWith(p)).count();
        }

        void await(String e) throws InterruptedException {
            await(e, 1);
        }

        void await(String e, int times) throws InterruptedException {
            long end = System.currentTimeMillis() + 3_000;
            while (count(e) < times && System.currentTimeMillis() < end) {
                Thread.sleep(10);
            }
            assertTrue(count(e) >= times, "expected \"" + e + "\" x" + times + " but view got " + events);
        }
    }
}
