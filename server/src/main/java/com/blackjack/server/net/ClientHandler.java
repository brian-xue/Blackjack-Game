package com.blackjack.server.net;

import com.blackjack.engine.game.IllegalActionException;
import com.blackjack.protocol.ErrorCode;
import com.blackjack.protocol.Message;
import com.blackjack.protocol.MessageType;
import com.blackjack.protocol.Payloads;
import com.blackjack.server.RequestException;
import com.blackjack.server.auth.AuthService;
import com.blackjack.server.db.Account;
import com.blackjack.server.room.PlayerConnection;
import com.blackjack.server.room.Room;
import com.blackjack.server.room.RoomManager;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import java.util.logging.Logger;


public class ClientHandler implements Runnable, PlayerConnection {
    private static final Logger LOG = Logger.getLogger(ClientHandler.class.getName());
    /** The client pings every 10 s, so 30 s of silence means it's gone. */
    static final int READ_TIMEOUT_MILLIS = 30_000;

    private final Socket socket;
    private final BufferedReader in;
    private final BufferedWriter out;
    private final JsonCodec codec;
    private final AuthService auth;
    private final RoomManager rooms;
    private volatile Account account;   // null until logged in
    private volatile Room room;         // null when not in a room

    public ClientHandler(Socket socket, AuthService auth, RoomManager rooms) throws IOException {
        this.socket = socket;
        this.auth = auth;
        this.rooms = rooms;
        this.codec = new JsonCodec();
        this.in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        this.out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
    }

    @Override
    public void run() {
        try {
            socket.setSoTimeout(READ_TIMEOUT_MILLIS);
            String line;
            while ((line = in.readLine()) != null) {   // null: the client closed the connection
                if (!line.isBlank()) {
                    handleLine(line);
                }
            }
        } catch (SocketTimeoutException e) {
            LOG.info(() -> "Client timed out: " + describe());
        } catch (IOException e) {
            // connection reset, or close() was called after a failed send: treat as a disconnect
            LOG.fine(() -> "Connection closed: " + describe() + " (" + e.getMessage() + ")");
        } finally {
            cleanup();
        }
    }

    private void handleLine(String line) {
        Message request = null;
        try {
            request = codec.decode(line);
            dispatch(request);
        } catch (RequestException e) {
            sendError(request, e.code(), e.getMessage());
        } catch (IllegalActionException e) {
            ErrorCode code = e.code() != null ? e.code() : ErrorCode.ACTION_NOT_ALLOWED;
            sendError(request, code, e.getMessage());
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Unexpected error handling " + line + " from " + describe(), e);
            sendError(request, ErrorCode.SERVER_ERROR, ErrorCode.SERVER_ERROR.defaultText());
        }
    }

    // ---- dispatch ----

    private void dispatch(Message m) {
        MessageType type = m.type();

        // allowed before login
        switch (type) {
            case PING -> {
                send(Message.reply(m, MessageType.PONG, new Payloads.Empty()));
                return;
            }
            case REGISTER, LOGIN -> {
                handleLogin(m);
                return;
            }
            default -> { }
        }

        if (account == null) {
            throw new RequestException(ErrorCode.NOT_LOGGED_IN);
        }

        switch (type) {
            case CREATE_ROOM -> {
                requireNoRoom();
                enterRoom(m, rooms.createRoom(this));
            }
            case CREATE_SOLO -> {
                requireNoRoom();
                enterRoom(m, rooms.createSoloRoom(this));
            }
            case JOIN_ROOM -> {
                requireNoRoom();
                String code = payload(m, Payloads.JoinRoom.class).code();
                if (code == null || code.isBlank()) {
                    throw new RequestException(ErrorCode.BAD_MESSAGE, "Room code is missing.");
                }
                enterRoom(m, rooms.join(code.trim().toUpperCase(), this));
            }
            case LEAVE_ROOM -> {
                Room r = requireRoom();
                room = null;   // forget it first, so a failure in leave() can't leave us stuck "in" it
                r.leave(this);
            }
            case START_GAME -> requireRoom().startGame(this);
            case KICK_PLAYER -> requireRoom().kick(this, payload(m, Payloads.Kick.class).username());
            case PLACE_BET -> requireRoom().placeBet(this, payload(m, Payloads.Bet.class).amount());
            case ACTION -> {
                Payloads.ActionRequest req = payload(m, Payloads.ActionRequest.class);
                if (req.action() == null) {
                    throw new RequestException(ErrorCode.BAD_MESSAGE, "Action is missing or unknown.");
                }
                requireRoom().handleAction(this, req.action());
            }
            default -> throw new RequestException(ErrorCode.BAD_MESSAGE, type + " cannot be sent by a client.");
        }
    }

    private void handleLogin(Message m) {
        if (account != null) {
            throw new RequestException(ErrorCode.ALREADY_LOGGED_IN);
        }
        Payloads.Credentials creds = payload(m, Payloads.Credentials.class);
        char[] password = creds.password() == null ? null : creds.password().toCharArray();
        Account a = m.type() == MessageType.REGISTER
                ? auth.register(creds.username(), password, this)
                : auth.login(creds.username(), password, this);
        account = a;
        send(Message.reply(m, MessageType.LOGIN_OK, new Payloads.LoginOk(a.username(), a.chips())));
    }

    /** Stores the room and replies ROOM_JOINED. */
    private void enterRoom(Message m, Room r) {
        room = r;
        send(Message.reply(m, MessageType.ROOM_JOINED,
                new Payloads.RoomJoined(r.code(), r.isSolo(), r.hostUsername())));
    }

    private void requireNoRoom() {
        if (room != null) {
            throw new RequestException(ErrorCode.ALREADY_IN_ROOM);
        }
    }

    private Room requireRoom() {
        Room r = room;
        if (r == null) {
            throw new RequestException(ErrorCode.ROOM_NOT_FOUND, "You are not in a room.");
        }
        return r;
    }

    /** The payload as the expected record; a missing payload (decoded as Empty) is a bad message. */
    private static <T> T payload(Message m, Class<T> cls) {
        Object p = m.payload();
        if (!cls.isInstance(p)) {
            throw new RequestException(ErrorCode.BAD_MESSAGE, m.type() + " needs a payload.");
        }
        return cls.cast(p);
    }

    // ---- PlayerConnection ----

    @Override
    public long accountId() {
        Account a = account;
        return a == null ? -1 : a.id();
    }

    @Override
    public String username() {
        Account a = account;
        return a == null ? null : a.username();
    }

    /** Synchronized: broadcasts arrive from other players' threads and the timer thread. */
    @Override
    public synchronized void send(Message m) {
        try {
            out.write(codec.encode(m));
            out.newLine();
            out.flush();
        } catch (IOException e) {
            close();   // the read loop then ends and cleans up
        }
    }

    @Override
    public boolean isOpen() {
        return !socket.isClosed();
    }

    @Override
    public void leftRoom() {
        room = null;
    }

    // ---- shutdown ----
    private void cleanup() {
        Room r = room;
        room = null;
        if (r != null) {
            try {
                r.onDisconnect(this);
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "Room cleanup failed for " + describe(), e);
            }
        }
        Account a = account;
        if (a != null) {
            try {
                auth.logout(a, this);
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "Logout failed for " + describe(), e);
            }
        }
        close();
    }

    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // already closed
        }
    }

    private void sendError(Message request, ErrorCode code, String text) {
        int requestId = request == null ? 0 : request.requestId();  
        send(new Message(MessageType.ERROR, requestId, new Payloads.Error(code, text)));
    }

    private String describe() {
        String name = username();
        return (name == null ? "anonymous" : name) + "@" + socket.getRemoteSocketAddress();
    }
}
