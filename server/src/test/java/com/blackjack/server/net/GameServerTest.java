package com.blackjack.server.net;

import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.server.auth.AuthService;
import com.blackjack.server.auth.PasswordHasher;
import com.blackjack.server.auth.SessionRegistry;
import com.blackjack.server.db.AccountDao;
import com.blackjack.server.db.Database;
import com.blackjack.server.db.ChipLedger;
import com.blackjack.server.db.HandHistoryDao;
import com.blackjack.server.room.RoomManager;
import com.blackjack.server.room.TurnTimer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Tests for the accept loop: many clients, a failing client, and shutdown. */
public class GameServerTest {

    private Database db;
    private AuthService auth;
    private RoomManager rooms;
    private TurnTimer timer;
    private GameServer server;
    private Thread acceptThread;

    @BeforeEach
    void setUp() {
        db = new Database("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        db.init();
        AccountDao accounts = new AccountDao();
        auth = new AuthService(db, accounts, new PasswordHasher(1_000), new SessionRegistry());
        timer = new TurnTimer();
        rooms = new RoomManager(new ChipLedger(db, accounts, new HandHistoryDao()), timer);
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        if (server != null) {
            server.stop();
        }
        if (acceptThread != null) {
            acceptThread.join(5_000);
        }
        timer.shutdown();
        db.close();
    }

    private void startServer(GameServer.ClientHandlerFactory factory) throws IOException {
        server = new GameServer(0, factory);           // any free port
        acceptThread = new Thread(server::start, "accept-loop");
        acceptThread.start();
    }

    private GameServer.ClientHandlerFactory realFactory() {
        return socket -> new ClientHandler(socket, auth, rooms);
    }

    /** Opens a connection, sends PING, and returns the reply line. */
    private String ping(Socket s, int id) throws IOException {
        s.setSoTimeout(5_000);
        PrintWriter out = new PrintWriter(s.getOutputStream(), true, StandardCharsets.UTF_8);
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        out.println("{\"type\":\"PING\",\"requestId\":" + id + "}");
        return in.readLine();
    }

    @Test
    void servesSeveralClientsAtOnce() throws IOException {
        startServer(realFactory());
        try (Socket a = new Socket("127.0.0.1", server.port());
             Socket b = new Socket("127.0.0.1", server.port());
             Socket c = new Socket("127.0.0.1", server.port())) {
            // each client is served on its own thread, so all three answer
            assertTrue(ping(a, 1).contains("PONG"));
            assertTrue(ping(b, 2).contains("PONG"));
            assertTrue(ping(c, 3).contains("PONG"));
        }
    }

    @Test
    void oneFailingClientDoesNotStopTheServer() throws IOException {
        AtomicInteger calls = new AtomicInteger();
        startServer(socket -> {
            if (calls.incrementAndGet() == 1) {
                throw new IOException("simulated failure for the first client");
            }
            return new ClientHandler(socket, auth, rooms);
        });

        try (Socket first = new Socket("127.0.0.1", server.port())) {
            first.setSoTimeout(5_000);
            // the server closed this one: reading gives end-of-stream (or a reset)
            try {
                assertEquals(-1, first.getInputStream().read());
            } catch (IOException reset) {
                // also acceptable: the connection was reset
            }
        }
        try (Socket second = new Socket("127.0.0.1", server.port())) {
            assertTrue(ping(second, 1).contains("PONG")); // still accepting
        }
    }

    @Test
    void stopDisconnectsClientsAndEndsTheAcceptLoop() throws Exception {
        startServer(realFactory());
        try (Socket client = new Socket("127.0.0.1", server.port())) {
            assertTrue(ping(client, 1).contains("PONG"));

            server.stop();

            // the client sees end-of-stream right away instead of waiting for the 30 s timeout
            client.setSoTimeout(5_000);
            try {
                assertEquals(-1, client.getInputStream().read());
            } catch (IOException reset) {
                // a reset also means the server closed it
            }
            acceptThread.join(5_000);
            assertFalse(acceptThread.isAlive(), "start() should return after stop()");
        }
    }

    @Test
    void portAlreadyInUseFailsInTheConstructor() throws IOException {
        try (ServerSocket taken = new ServerSocket(0)) {
            assertThrows(IOException.class, () -> new GameServer(taken.getLocalPort(), realFactory()));
        }
    }
}
