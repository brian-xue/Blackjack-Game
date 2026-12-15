package com.blackjack.server.net;

import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.protocol.ErrorCode;
import com.blackjack.protocol.Message;
import com.blackjack.protocol.MessageType;
import com.blackjack.protocol.Payloads;
import com.blackjack.server.auth.AuthService;
import com.blackjack.server.auth.PasswordHasher;
import com.blackjack.server.auth.SessionRegistry;
import com.blackjack.server.db.AccountDao;
import com.blackjack.server.db.ChipLedger;
import com.blackjack.server.db.Database;
import com.blackjack.server.db.HandHistoryDao;
import com.blackjack.protocol.TableSnapshot;
import com.blackjack.server.room.RoomManager;
import com.blackjack.server.room.TurnTimer;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Talks to real ClientHandlers over local sockets, with an in-memory database.
 * Covers login, errors, disconnects and the room messages.
 */
public class ClientHandlerTest {

    private Database db;
    private AuthService auth;
    private ServerSocket server;
    private ExecutorService pool;
    private TurnTimer timer;
    private RoomManager rooms;
    private final List<TestClient> clients = new ArrayList<>();
    private final JsonCodec codec = new JsonCodec();

    @BeforeEach
    void setUp() throws IOException {
        db = new Database("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        db.init();
        AccountDao accounts = new AccountDao();
        auth = new AuthService(db, accounts, new PasswordHasher(1_000), new SessionRegistry());
        timer = new TurnTimer();
        rooms = new RoomManager(new ChipLedger(db, accounts, new HandHistoryDao()), timer);

        server = new ServerSocket(0); // any free port
        pool = Executors.newCachedThreadPool();
        pool.submit(() -> {
            while (!server.isClosed()) {
                try {
                    Socket s = server.accept();
                    pool.submit(new ClientHandler(s, auth, rooms));
                } catch (IOException e) {
                    return null; // server closed
                }
            }
            return null;
        });
    }

    @AfterEach
    void tearDown() throws IOException {
        for (TestClient c : clients) {
            c.close();
        }
        server.close();
        pool.shutdownNow();
        timer.shutdown();
        db.close();
    }

    // ---- a tiny line-based client ----

    private final class TestClient {
        final Socket socket;
        final BufferedReader in;
        final BufferedWriter out;

        TestClient() throws IOException {
            socket = new Socket("127.0.0.1", server.getLocalPort());
            socket.setSoTimeout(5_000); // a missing reply fails the test instead of hanging
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        }

        void sendLine(String line) throws IOException {
            out.write(line);
            out.newLine();
            out.flush();
        }

        Message receive() throws IOException {
            String line = in.readLine();
            assertNotNull(line, "server closed the connection");
            return codec.decode(line);
        }

        Message request(String line) throws IOException {
            sendLine(line);
            return receive();
        }

        /** Reads past other messages (room broadcasts can arrive in any order) until one of this type. */
        Message waitFor(MessageType type) throws IOException {
            for (int i = 0; i < 100; i++) {
                Message m = receive();
                if (m.type() == type) {
                    return m;
                }
            }
            throw new AssertionError("no " + type + " in 100 messages");
        }

        void close() throws IOException {
            socket.close();
        }
    }

    private TestClient connect() throws IOException {
        TestClient c = new TestClient();
        clients.add(c);
        return c;
    }

    private static String credentials(String type, int id, String user, String pw) {
        return "{\"type\":\"" + type + "\",\"requestId\":" + id
                + ",\"payload\":{\"username\":\"" + user + "\",\"password\":\"" + pw + "\"}}";
    }

    private static void assertError(ErrorCode expected, int requestId, Message reply) {
        assertEquals(MessageType.ERROR, reply.type());
        assertEquals(requestId, reply.requestId());
        assertEquals(expected, reply.payloadAs(Payloads.Error.class).code());
    }

    // ---- tests ----

    @Test
    void pingGetsPongWithSameRequestId() throws IOException {
        Message reply = connect().request("{\"type\":\"PING\",\"requestId\":7}");
        assertEquals(MessageType.PONG, reply.type());
        assertEquals(7, reply.requestId());
    }

    @Test
    void registerRepliesLoginOkWithStartingChips() throws IOException {
        Message reply = connect().request(credentials("REGISTER", 1, "alice", "secret123"));
        assertEquals(MessageType.LOGIN_OK, reply.type());
        assertEquals(1, reply.requestId());
        Payloads.LoginOk ok = reply.payloadAs(Payloads.LoginOk.class);
        assertEquals("alice", ok.username());
        assertEquals(AuthService.STARTING_CHIPS, ok.chips());
    }

    @Test
    void requestsBeforeLoginAreRefused() throws IOException {
        TestClient c = connect();
        assertError(ErrorCode.NOT_LOGGED_IN, 3, c.request("{\"type\":\"PLACE_BET\",\"requestId\":3,\"payload\":{\"amount\":20}}"));
        assertError(ErrorCode.NOT_LOGGED_IN, 4, c.request("{\"type\":\"CREATE_SOLO\",\"requestId\":4}"));
    }

    @Test
    void wrongPasswordIsBadCredentials() throws IOException {
        TestClient a = connect();
        a.request(credentials("REGISTER", 1, "alice", "secret123"));
        a.close();

        Message reply = connect().request(credentials("LOGIN", 2, "alice", "wrong-pw"));
        assertError(ErrorCode.BAD_CREDENTIALS, 2, reply);
    }

    @Test
    void badInputGivesBadMessageAndConnectionStaysOpen() throws IOException {
        TestClient c = connect();
        assertError(ErrorCode.BAD_MESSAGE, 0, c.request("hello"));                         // not JSON
        assertError(ErrorCode.BAD_MESSAGE, 0, c.request("[1,2,3]"));                       // not an object
        assertError(ErrorCode.BAD_MESSAGE, 0, c.request("{\"type\":\"NOPE\"}"));           // unknown type
        assertError(ErrorCode.BAD_MESSAGE, 0, c.request("{\"requestId\":5}"));             // no type
        assertError(ErrorCode.BAD_MESSAGE, 6, c.request("{\"type\":\"LOGIN\",\"requestId\":6}")); // no payload

        Message pong = c.request("{\"type\":\"PING\",\"requestId\":9}");                  // still alive
        assertEquals(MessageType.PONG, pong.type());
    }

    @Test
    void secondLoginOnSameConnectionIsRefused() throws IOException {
        TestClient c = connect();
        c.request(credentials("REGISTER", 1, "alice", "secret123"));
        assertError(ErrorCode.ALREADY_LOGGED_IN, 2, c.request(credentials("LOGIN", 2, "alice", "secret123")));
    }

    @Test
    void sameAccountOnTwoConnectionsIsRefused() throws IOException {
        connect().request(credentials("REGISTER", 1, "alice", "secret123"));
        Message reply = connect().request(credentials("LOGIN", 2, "alice", "secret123"));
        assertError(ErrorCode.ALREADY_LOGGED_IN, 2, reply);
    }

    @Test
    void disconnectLogsTheAccountOut() throws Exception {
        TestClient first = connect();
        first.request(credentials("REGISTER", 1, "alice", "secret123"));
        first.close();

        // the server notices the close on its own thread; retry briefly until the session is released
        Message reply = null;
        for (int i = 0; i < 50; i++) {
            reply = connect().request(credentials("LOGIN", 2, "alice", "secret123"));
            if (reply.type() == MessageType.LOGIN_OK) {
                break;
            }
            Thread.sleep(100);
        }
        assertEquals(MessageType.LOGIN_OK, reply.type());
    }

    @Test
    void roomCommandsWithoutARoomAreRefused() throws IOException {
        TestClient c = connect();
        c.request(credentials("REGISTER", 1, "alice", "secret123"));
        assertError(ErrorCode.ROOM_NOT_FOUND, 2, c.request("{\"type\":\"LEAVE_ROOM\",\"requestId\":2}"));
        assertError(ErrorCode.ROOM_NOT_FOUND, 3, c.request("{\"type\":\"START_GAME\",\"requestId\":3}"));
        assertError(ErrorCode.ROOM_NOT_FOUND, 4,
                c.request("{\"type\":\"ACTION\",\"requestId\":4,\"payload\":{\"action\":\"HIT\"}}"));
    }

    @Test
    void malformedRoomRequestsAreBadMessages() throws IOException {
        TestClient c = connect();
        c.request(credentials("REGISTER", 1, "alice", "secret123"));
        // unknown action name: Gson reads it as null
        assertError(ErrorCode.BAD_MESSAGE, 2,
                c.request("{\"type\":\"ACTION\",\"requestId\":2,\"payload\":{\"action\":\"FLY\"}}"));
        assertError(ErrorCode.BAD_MESSAGE, 3,
                c.request("{\"type\":\"JOIN_ROOM\",\"requestId\":3,\"payload\":{\"code\":\"  \"}}"));
        // a server → client type sent by the client
        assertError(ErrorCode.BAD_MESSAGE, 4,
                c.request("{\"type\":\"BALANCE\",\"requestId\":4,\"payload\":{\"chips\":99999}}"));
    }

    // ---- rooms ----

    private TestClient loggedIn(String name) throws IOException {
        TestClient c = connect();
        assertEquals(MessageType.LOGIN_OK, c.request(credentials("REGISTER", 1, name, "secret123")).type());
        return c;
    }

    @Test
    void soloRoomPlaysAFullRoundOverTheNetwork() throws IOException {
        TestClient alice = loggedIn("alice");
        alice.sendLine("{\"type\":\"CREATE_SOLO\",\"requestId\":2}");
        Payloads.RoomJoined joined = alice.waitFor(MessageType.ROOM_JOINED).payloadAs(Payloads.RoomJoined.class);
        assertTrue(joined.solo());
        assertEquals("alice", joined.host());

        alice.sendLine("{\"type\":\"PLACE_BET\",\"requestId\":3,\"payload\":{\"amount\":10}}");
        assertEquals(990, alice.waitFor(MessageType.BALANCE).payloadAs(Payloads.Balance.class).chips());

        // stand whenever it is our turn, until the round is settled (a blackjack settles at once)
        while (true) {
            Message m = alice.receive();
            if (m.type() == MessageType.ROUND_RESULT) {
                break;
            }
            if (m.type() == MessageType.TABLE_STATE
                    && "alice".equals(m.payloadAs(TableSnapshot.class).currentTurnPlayer())) {
                alice.sendLine("{\"type\":\"ACTION\",\"requestId\":4,\"payload\":{\"action\":\"STAND\"}}");
            }
            assertNotEquals(MessageType.ERROR, m.type(), () -> "unexpected " + m);
        }
        long chips = alice.waitFor(MessageType.BALANCE).payloadAs(Payloads.Balance.class).chips();
        // lose, push, win or blackjack (3:2)
        assertTrue(List.of(990L, 1000L, 1010L, 1015L).contains(chips), "unexpected balance " + chips);
    }

    @Test
    void secondPlayerJoinsByCodeAndUnknownOrPrivateCodesAreRefused() throws IOException {
        TestClient alice = loggedIn("alice");
        alice.sendLine("{\"type\":\"CREATE_ROOM\",\"requestId\":2}");
        String code = alice.waitFor(MessageType.ROOM_JOINED).payloadAs(Payloads.RoomJoined.class).code();
        assertEquals(6, code.length());

        TestClient bob = loggedIn("bob");
        bob.sendLine("{\"type\":\"JOIN_ROOM\",\"requestId\":3,\"payload\":{\"code\":\" " + code.toLowerCase() + " \"}}");
        Payloads.RoomJoined joined = bob.waitFor(MessageType.ROOM_JOINED).payloadAs(Payloads.RoomJoined.class);
        assertEquals(code, joined.code());
        assertEquals("alice", joined.host());
        assertEquals(List.of("alice", "bob"),
                alice.waitFor(MessageType.ROOM_UPDATE).payloadAs(Payloads.RoomUpdate.class).players());

        TestClient carol = loggedIn("carol");
        assertError(ErrorCode.ROOM_NOT_FOUND, 4,
                carol.request("{\"type\":\"JOIN_ROOM\",\"requestId\":4,\"payload\":{\"code\":\"ZZZZZZ\"}}"));

        TestClient dave = loggedIn("dave");
        dave.sendLine("{\"type\":\"CREATE_SOLO\",\"requestId\":5}");
        String soloCode = dave.waitFor(MessageType.ROOM_JOINED).payloadAs(Payloads.RoomJoined.class).code();
        assertError(ErrorCode.ROOM_PRIVATE, 6,
                carol.request("{\"type\":\"JOIN_ROOM\",\"requestId\":6,\"payload\":{\"code\":\"" + soloCode + "\"}}"));
    }

    @Test
    void hostDisconnectingPassesHostAndTheLastToLeaveRemovesTheRoom() throws Exception {
        TestClient alice = loggedIn("alice");
        alice.sendLine("{\"type\":\"CREATE_ROOM\",\"requestId\":2}");
        String code = alice.waitFor(MessageType.ROOM_JOINED).payloadAs(Payloads.RoomJoined.class).code();
        TestClient bob = loggedIn("bob");
        bob.sendLine("{\"type\":\"JOIN_ROOM\",\"requestId\":3,\"payload\":{\"code\":\"" + code + "\"}}");
        bob.waitFor(MessageType.ROOM_JOINED);
        assertEquals(1, rooms.roomCount());

        alice.close();
        Payloads.RoomUpdate update;
        do {
            update = bob.waitFor(MessageType.ROOM_UPDATE).payloadAs(Payloads.RoomUpdate.class);
        } while (update.players().size() != 1);
        assertEquals("bob", update.host());

        bob.sendLine("{\"type\":\"LEAVE_ROOM\",\"requestId\":4}");
        for (int i = 0; i < 50 && rooms.roomCount() > 0; i++) {
            Thread.sleep(20);
        }
        assertEquals(0, rooms.roomCount());

        // bob is out of the room and can make a new one
        bob.sendLine("{\"type\":\"CREATE_ROOM\",\"requestId\":5}");
        assertEquals(MessageType.ROOM_JOINED, bob.waitFor(MessageType.ROOM_JOINED).type());
    }
}
