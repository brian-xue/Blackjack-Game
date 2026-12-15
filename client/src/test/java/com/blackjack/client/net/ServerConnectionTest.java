package com.blackjack.client.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.blackjack.protocol.ErrorCode;
import com.blackjack.protocol.Message;
import com.blackjack.protocol.MessageType;
import com.blackjack.protocol.Payloads;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tests ServerConnection against a tiny fake server in the same JVM: a ServerSocket whose
 * accepted socket the test reads from and writes JSON lines to by hand.
 */
class ServerConnectionTest {

    private static final String HOST = InetAddress.getLoopbackAddress().getHostAddress();

    private ServerSocket serverSocket;
    private ServerConnection conn;
    private Socket peer;          // the fake server's end of the connection
    private BufferedReader fromClient;
    private PrintWriter toClient;

    @BeforeEach
    void setUp() throws IOException {
        // bind to 127.0.0.1 and connect to it by number: "localhost" can resolve to the IPv6
        // address, where another program may be listening on the same port
        serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        serverSocket.setSoTimeout(3_000); // accept() never waits forever
    }

    @AfterEach
    void tearDown() throws IOException {
        if (conn != null) {
            conn.close();
        }
        if (peer != null) {
            peer.close();
        }
        serverSocket.close();
    }

    /** Connects a ServerConnection with the given timeouts and accepts it on the fake server. */
    private void connect(long requestTimeoutMillis, long pingMillis) throws IOException {
        conn = new ServerConnection(requestTimeoutMillis, pingMillis);
        conn.connect(HOST, serverSocket.getLocalPort());
        acceptPeer();
    }

    private void connect() throws IOException {
        connect(2_000, 60_000); // ping effectively off
    }

    private void acceptPeer() throws IOException {
        peer = serverSocket.accept();
        peer.setSoTimeout(3_000);
        fromClient = new BufferedReader(new InputStreamReader(peer.getInputStream(), StandardCharsets.UTF_8));
        toClient = new PrintWriter(peer.getOutputStream(), true, StandardCharsets.UTF_8);
    }

    /** Reads the next line the client sent, as JSON. */
    private JsonObject nextFromClient() throws IOException {
        String line = fromClient.readLine();
        assertTrue(line != null, "client closed the connection");
        return JsonParser.parseString(line).getAsJsonObject();
    }

    private void reply(int requestId, String type, String payloadJson) {
        toClient.println("{\"type\":\"" + type + "\",\"requestId\":" + requestId
                + (payloadJson == null ? "" : ",\"payload\":" + payloadJson) + "}");
    }

    private static Message get(CompletableFuture<Message> f) throws Exception {
        return f.get(3, TimeUnit.SECONDS);
    }

    // ------------------------------------------------------------------ requests

    @Test
    void requestIsAnsweredByTheReplyWithTheSameRequestId() throws Exception {
        connect();
        CompletableFuture<Message> f = conn.request(MessageType.LOGIN,
                new Payloads.Credentials("alice", "secret1"));

        JsonObject sent = nextFromClient();
        assertEquals("LOGIN", sent.get("type").getAsString());
        assertEquals("alice", sent.getAsJsonObject("payload").get("username").getAsString());
        int id = sent.get("requestId").getAsInt();
        assertTrue(id != 0, "requests must never use requestId 0");

        reply(id, "LOGIN_OK", "{\"username\":\"alice\",\"chips\":1000}");
        Message m = get(f);
        assertEquals(MessageType.LOGIN_OK, m.type());
        Payloads.LoginOk ok = m.payloadAs(Payloads.LoginOk.class); // decoded into the real record
        assertEquals(1000, ok.chips());
    }

    @Test
    void repliesInAnyOrderCompleteTheRightFutures() throws Exception {
        connect();
        CompletableFuture<Message> a = conn.request(MessageType.PING, new Payloads.Empty());
        CompletableFuture<Message> b = conn.request(MessageType.CREATE_ROOM, new Payloads.Empty());
        int idA = nextFromClient().get("requestId").getAsInt();
        int idB = nextFromClient().get("requestId").getAsInt();
        assertTrue(idA != idB);

        reply(idB, "ROOM_JOINED", "{\"code\":\"ABC234\",\"solo\":false,\"host\":true}");
        reply(idA, "PONG", null);

        assertEquals(MessageType.ROOM_JOINED, get(b).type());
        assertEquals(MessageType.PONG, get(a).type());
    }

    @Test
    void errorReplyCompletesTheFutureNormally() throws Exception {
        connect();
        CompletableFuture<Message> f = conn.request(MessageType.LOGIN,
                new Payloads.Credentials("alice", "wrong"));
        int id = nextFromClient().get("requestId").getAsInt();
        reply(id, "ERROR", "{\"code\":\"BAD_CREDENTIALS\",\"message\":\"Wrong username or password\"}");

        Message m = get(f);
        assertEquals(MessageType.ERROR, m.type());
        assertEquals(ErrorCode.BAD_CREDENTIALS, m.payloadAs(Payloads.Error.class).code());
    }

    @Test
    void unansweredRequestTimesOut() throws Exception {
        connect(200, 60_000);
        CompletableFuture<Message> f = conn.request(MessageType.PING, new Payloads.Empty());
        nextFromClient(); // server reads it but never answers

        ExecutionException e = assertThrows(ExecutionException.class, () -> f.get(3, TimeUnit.SECONDS));
        assertInstanceOf(TimeoutException.class, e.getCause());
        assertTrue(conn.isConnected(), "a timeout alone does not close the connection");
    }

    @Test
    void lateReplyAfterTimeoutGoesNowhere() throws Exception {
        List<Message> pushed = new CopyOnWriteArrayList<>();
        connect(200, 60_000);
        conn.setListener(pushed::add);
        CompletableFuture<Message> f = conn.request(MessageType.PING, new Payloads.Empty());
        int id = nextFromClient().get("requestId").getAsInt();
        assertThrows(ExecutionException.class, () -> f.get(3, TimeUnit.SECONDS));

        reply(id, "PONG", null);                         // too late: dropped
        reply(0, "BALANCE", "{\"chips\":5}");            // the next push still arrives
        waitUntil(() -> !pushed.isEmpty());
        assertEquals(1, pushed.size());
        assertEquals(MessageType.BALANCE, pushed.get(0).type());
    }

    @Test
    void requestWhenNotConnectedFailsImmediately() {
        conn = new ServerConnection();
        CompletableFuture<Message> f = conn.request(MessageType.PING, new Payloads.Empty());
        assertTrue(f.isCompletedExceptionally());
        assertThrows(IllegalStateException.class, () -> conn.send(Message.of(MessageType.PING, new Payloads.Empty())));
    }

    // ------------------------------------------------------------------ pushes

    @Test
    void pushedMessagesGoToTheListener() throws Exception {
        BlockingQueue<Message> pushed = new LinkedBlockingQueue<>();
        connect();
        conn.setListener(pushed::add);

        reply(0, "BALANCE", "{\"chips\":980}");
        Message m = pushed.poll(3, TimeUnit.SECONDS);
        assertEquals(MessageType.BALANCE, m.type());
        assertEquals(980, m.payloadAs(Payloads.Balance.class).chips());
    }

    @Test
    void replyToAnUnknownRequestIdIsTreatedAsAPush() throws Exception {
        BlockingQueue<Message> pushed = new LinkedBlockingQueue<>();
        connect();
        conn.setListener(pushed::add);
        reply(999, "BALANCE", "{\"chips\":1}");
        assertEquals(MessageType.BALANCE, pushed.poll(3, TimeUnit.SECONDS).type());
    }

    @Test
    void badLinesAndListenerExceptionsDoNotStopTheReader() throws Exception {
        BlockingQueue<Message> pushed = new LinkedBlockingQueue<>();
        connect();
        conn.setListener(m -> {
            if (m.type() == MessageType.KICKED) {
                throw new RuntimeException("bug in the listener");
            }
            pushed.add(m);
        });

        toClient.println("not json");
        toClient.println("");
        toClient.println("{\"type\":\"NOT_A_TYPE\"}");
        reply(0, "KICKED", null);
        reply(0, "BALANCE", "{\"chips\":7}");

        Message m = pushed.poll(3, TimeUnit.SECONDS);
        assertEquals(MessageType.BALANCE, m.type());
        assertTrue(conn.isConnected());
    }

    // ------------------------------------------------------------------ disconnects

    @Test
    void serverClosingFailsPendingRequestsAndCallsOnDisconnectOnce() throws Exception {
        AtomicInteger disconnects = new AtomicInteger();
        CountDownLatch disconnected = new CountDownLatch(1);
        connect();
        conn.setOnDisconnect(() -> {
            disconnects.incrementAndGet();
            disconnected.countDown();
        });
        CompletableFuture<Message> f = conn.request(MessageType.PING, new Payloads.Empty());
        nextFromClient();

        peer.close();

        assertTrue(disconnected.await(3, TimeUnit.SECONDS));
        ExecutionException e = assertThrows(ExecutionException.class, () -> f.get(3, TimeUnit.SECONDS));
        assertInstanceOf(IOException.class, e.getCause());
        assertFalse(conn.isConnected());
        Thread.sleep(100);
        assertEquals(1, disconnects.get());
        assertTrue(conn.request(MessageType.PING, new Payloads.Empty()).isCompletedExceptionally());
    }

    @Test
    void closeByUserFailsPendingButDoesNotCallOnDisconnect() throws Exception {
        AtomicInteger disconnects = new AtomicInteger();
        connect();
        conn.setOnDisconnect(disconnects::incrementAndGet);
        CompletableFuture<Message> f = conn.request(MessageType.PING, new Payloads.Empty());

        conn.close();
        conn.close(); // twice is fine

        assertThrows(ExecutionException.class, () -> f.get(3, TimeUnit.SECONDS));
        assertEquals(null, fromClientUntilEnd(), "server sees the connection end");
        Thread.sleep(100);
        assertEquals(0, disconnects.get());
        assertFalse(conn.isConnected());
    }

    @Test
    void canReconnectAfterADisconnect() throws Exception {
        CountDownLatch disconnected = new CountDownLatch(1);
        connect();
        conn.setOnDisconnect(disconnected::countDown);
        peer.close();
        assertTrue(disconnected.await(3, TimeUnit.SECONDS));

        conn.connect(HOST, serverSocket.getLocalPort());
        acceptPeer();
        CompletableFuture<Message> f = conn.request(MessageType.PING, new Payloads.Empty());
        reply(nextFromClient().get("requestId").getAsInt(), "PONG", null);
        assertEquals(MessageType.PONG, get(f).type());
    }

    @Test
    void connectTwiceIsRefusedAndAFailedConnectLeavesItDisconnected() throws Exception {
        connect();
        assertThrows(IllegalStateException.class, () -> conn.connect(HOST, serverSocket.getLocalPort()));

        ServerConnection other = new ServerConnection();
        int closedPort;
        try (ServerSocket tmp = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            closedPort = tmp.getLocalPort();
        }
        assertThrows(IOException.class, () -> other.connect(HOST, closedPort));
        assertFalse(other.isConnected());
    }

    // ------------------------------------------------------------------ ping

    @Test
    void sendsPingRegularlyAndPongsDoNotReachTheListener() throws Exception {
        List<Message> pushed = new CopyOnWriteArrayList<>();
        connect(2_000, 100);
        conn.setListener(pushed::add);

        for (int i = 0; i < 3; i++) {
            JsonObject ping = nextFromClient();
            assertEquals("PING", ping.get("type").getAsString());
            reply(ping.get("requestId").getAsInt(), "PONG", null);
        }
        Thread.sleep(50);
        assertTrue(pushed.isEmpty(), "PONG replies are matched, not pushed");
    }

    @Test
    void serverThatStopsAnsweringPingIsTreatedAsDisconnected() throws Exception {
        CountDownLatch disconnected = new CountDownLatch(1);
        connect(150, 100);
        conn.setOnDisconnect(disconnected::countDown);
        // the fake server never answers
        assertTrue(disconnected.await(3, TimeUnit.SECONDS));
        assertFalse(conn.isConnected());
    }

    // ------------------------------------------------------------------ threads

    @Test
    void readerThreadIsADaemon() throws Exception {
        connect();
        boolean found = Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().equals("server-reader"))
                .allMatch(Thread::isDaemon);
        assertTrue(found);
    }

    @Test
    void manyThreadsSendingAtOnceNeverMixLines() throws Exception {
        connect();
        int threads = 8;
        int perThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<CompletableFuture<Message>> futures = new CopyOnWriteArrayList<>();
        CountDownLatch go = new CountDownLatch(1);
        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                go.await();
                for (int i = 0; i < perThread; i++) {
                    futures.add(conn.request(MessageType.PING, new Payloads.Empty()));
                }
                return null;
            });
        }
        go.countDown();

        Set<Integer> ids = new HashSet<>();
        for (int i = 0; i < threads * perThread; i++) {
            JsonObject m = nextFromClient(); // a mixed-up line would fail to parse here
            int id = m.get("requestId").getAsInt();
            assertTrue(ids.add(id), "requestIds are unique");
            reply(id, "PONG", null);
        }
        pool.shutdown();
        assertTrue(pool.awaitTermination(3, TimeUnit.SECONDS));
        List<Message> replies = new ArrayList<>();
        for (CompletableFuture<Message> f : futures) {
            replies.add(get(f));
        }
        assertEquals(threads * perThread, replies.size());
    }

    // ------------------------------------------------------------------ helpers

    private String fromClientUntilEnd() throws IOException {
        String line;
        while ((line = fromClient.readLine()) != null) {
            // skip anything sent before the close
        }
        return line;
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long end = System.currentTimeMillis() + 3_000;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < end) {
            Thread.sleep(10);
        }
        assertTrue(condition.getAsBoolean(), "condition not met in time");
    }
}
