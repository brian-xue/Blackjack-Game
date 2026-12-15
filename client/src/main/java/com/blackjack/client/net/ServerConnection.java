package com.blackjack.client.net;

// protocol
import com.blackjack.protocol.Message;
import com.blackjack.protocol.MessageType;
import com.blackjack.protocol.Payloads;

// socket and streams
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

// pending requests, ping timer, callbacks
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The client's socket connection to the server.
 */
public class ServerConnection {
    private static final Logger LOG = Logger.getLogger(ServerConnection.class.getName());

    public static final int CONNECT_TIMEOUT_MILLIS = 5_000;
    public static final long REQUEST_TIMEOUT_MILLIS = 10_000;
    public static final long PING_INTERVAL_MILLIS = 10_000;

    private final JsonCodec codec = new JsonCodec();
    private final Map<Integer, CompletableFuture<Message>> pending = new ConcurrentHashMap<>();
    private final AtomicInteger nextId = new AtomicInteger(0);
    private final long requestTimeoutMillis;
    private final long pingIntervalMillis;

    // Set by connect(), read by other threads: volatile so they see the new values.
    private volatile Socket socket;
    private volatile BufferedWriter writer;
    private volatile ScheduledExecutorService pingTimer;
    private volatile boolean connected;
    private volatile boolean closedByUser;

    private volatile Consumer<Message> onPush = m -> { };
    private volatile Runnable onDisconnect = () -> { };

    public ServerConnection() {
        this(REQUEST_TIMEOUT_MILLIS, PING_INTERVAL_MILLIS);
    }

    ServerConnection(long requestTimeoutMillis, long pingIntervalMillis) {
        this.requestTimeoutMillis = requestTimeoutMillis;
        this.pingIntervalMillis = pingIntervalMillis;
    }

    public synchronized void connect(String host, int port) throws IOException {
        if (connected) {
            throw new IllegalStateException("Already connected");
        }
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS);
            s.setTcpNoDelay(true); // small JSON lines: send them right away
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            writer = new BufferedWriter(
                    new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
            socket = s;
            closedByUser = false;
            connected = true;

            Thread reader = new Thread(() -> readLoop(s, in), "server-reader");
            reader.setDaemon(true); // never keeps the program running by itself
            reader.start();

            pingTimer = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "server-ping");
                t.setDaemon(true);
                return t;
            });
            pingTimer.scheduleAtFixedRate(this::ping,
                    pingIntervalMillis, pingIntervalMillis, TimeUnit.MILLISECONDS);
        } catch (IOException | RuntimeException e) {
            connected = false;
            closeQuietly(s);
            throw e;
        }
    }

    public void setListener(Consumer<Message> onPush) {
        this.onPush = onPush == null ? m -> { } : onPush;
    }

    public void setOnDisconnect(Runnable r) {
        this.onDisconnect = r == null ? () -> { } : r;
    }

    public boolean isConnected() {
        return connected;
    }

    /**
     * Sends one message as one JSON line. Synchronized so two threads (the EDT and the PING
     * timer) never mix their lines together. 
     */
    public synchronized void send(Message m) {
        if (!connected) {
            throw new IllegalStateException("Not connected");
        }
        try {
            writer.write(codec.encode(m));
            writer.newLine();
            writer.flush();
        } catch (IOException e) {
            LOG.log(Level.FINE, "Send failed, closing connection", e);
            closeQuietly(socket); // the reader thread sees this and calls onDisconnect
        }
    }

    /**
     * Sends a message and returns a future for the server's reply with the same requestId.
     * An ERROR reply completes the future normally (check {@code reply.type()}).
     * The future fails with TimeoutException after 10 s, or with IOException if the
     * connection is lost first.
     */
    public CompletableFuture<Message> request(MessageType type, Object payload) {
        if (!connected) {
            return CompletableFuture.failedFuture(new IOException("Not connected to server"));
        }
        int id = nextId.updateAndGet(i -> i == Integer.MAX_VALUE ? 1 : i + 1); // never 0
        CompletableFuture<Message> future = new CompletableFuture<>();
        pending.put(id, future);
        future.orTimeout(requestTimeoutMillis, TimeUnit.MILLISECONDS)
              .whenComplete((reply, err) -> pending.remove(id)); // no leftovers after a timeout

        try {
            send(new Message(type, id, payload));
        } catch (IllegalStateException e) {
            future.completeExceptionally(new IOException("Not connected to server"));
        }
        // The reader may have failed everything in `pending` just before we added this one.
        if (!connected) {
            future.completeExceptionally(new IOException("Connection lost"));
        }
        return future;
    }

    /** Closes the connection on purpose (logout, window closed). Safe to call more than once. */
    public void close() {
        closedByUser = true;
        connected = false;
        ScheduledExecutorService timer = pingTimer;
        if (timer != null) {
            timer.shutdownNow();
        }
        closeQuietly(socket); // ends the reader thread's readLine()
        failAllPending(new IOException("Connection closed"));
    }

    //   reader thread

    private void readLoop(Socket s, BufferedReader in) {
        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                Message m;
                try {
                    m = codec.decode(line);
                } catch (IllegalArgumentException e) {
                    LOG.warning("Ignoring bad message from server: " + e.getMessage());
                    continue;
                }
                dispatch(m);
            }
        } catch (IOException e) {

        } finally {
            boolean byUser = closedByUser;
            connected = false;
            ScheduledExecutorService timer = pingTimer;
            if (timer != null) {
                timer.shutdownNow();
            }
            closeQuietly(s);
            failAllPending(new IOException("Lost connection to server"));
            if (!byUser) {
                runSafely(onDisconnect);
            }
        }
    }

    private void dispatch(Message m) {
        if (m.requestId() != 0) {
            CompletableFuture<Message> f = pending.remove(m.requestId());
            if (f != null) {
                f.complete(m);
                return;
            }
            if (m.type() == MessageType.PONG) {
                return; // reply to a PING that already timed out: nobody cares
            }
        }
        try {
            onPush.accept(m);
        } catch (RuntimeException e) {
            // a bug in the listener must not kill the reader thread
            LOG.log(Level.WARNING, "Listener failed on " + m.type(), e);
        }
    }

    //  helpers

    /** Keeps the connection alive, and notices a server that stopped answering. */
    private void ping() {
        if (!connected) {
            return;
        }
        request(MessageType.PING, new Payloads.Empty()).whenComplete((reply, err) -> {
            if (err != null && connected) {
                LOG.warning("Server did not answer PING, closing connection");
                closeQuietly(socket); // reader thread then calls onDisconnect
            }
        });
    }

    private void failAllPending(Throwable cause) {
        for (Integer id : pending.keySet()) {
            CompletableFuture<Message> f = pending.remove(id);
            if (f != null) {
                f.completeExceptionally(cause);
            }
        }
    }

    private static void runSafely(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "onDisconnect callback failed", e);
        }
    }

    private static void closeQuietly(Socket s) {
        if (s == null) {
            return;
        }
        try {
            s.close();
        } catch (IOException ignored) {
            // closed
        }
    }
}
