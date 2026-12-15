package com.blackjack.server;

import com.blackjack.server.auth.AuthService;
import com.blackjack.server.auth.PasswordHasher;
import com.blackjack.server.auth.SessionRegistry;
import com.blackjack.server.db.AccountDao;
import com.blackjack.server.db.ChipLedger;
import com.blackjack.server.db.Database;
import com.blackjack.server.db.HandHistoryDao;
import com.blackjack.server.net.ClientHandler;
import com.blackjack.server.net.GameServer;
import com.blackjack.server.room.RoomManager;
import com.blackjack.server.room.TurnTimer;
import java.io.IOException;

/**
 * Builds every server object, connects them, and starts the accept loop.
 * Usage: java -jar server.jar [port] [dbPath]   (defaults: 5050 ./data/blackjack)
 */
public class ServerMain {
    public static final int DEFAULT_PORT = 5050;
    public static final String DEFAULT_DB_PATH = "./data/blackjack";

    public static void main(String[] args) {
        int port;
        try {
            port = args.length > 0 ? Integer.parseInt(args[0]) : DEFAULT_PORT;
        } catch (NumberFormatException e) {
            System.err.println("Port must be a number, got: " + args[0]);
            System.err.println("Usage: java -jar server.jar [port] [dbPath]");
            System.exit(2);
            return;
        }
        String dbPath = args.length > 1 ? args[1] : DEFAULT_DB_PATH;

        //database
        Database db = new Database("jdbc:h2:" + dbPath);
        db.init();

        //data access and chips
        AccountDao accounts = new AccountDao();
        HandHistoryDao history = new HandHistoryDao();
        ChipLedger ledger = new ChipLedger(db, accounts, history);

        // auth
        PasswordHasher hasher = new PasswordHasher();
        SessionRegistry sessions = new SessionRegistry();
        AuthService auth = new AuthService(db, accounts, hasher, sessions);

        // rooms
        TurnTimer timer = new TurnTimer();
        RoomManager rooms = new RoomManager(ledger, timer);

        //  network
        GameServer server;
        try {
            server = new GameServer(port, socket -> new ClientHandler(socket, auth, rooms));
        } catch (IOException e) {
            System.err.println("Could not listen on port " + port + ": " + e.getMessage());
            timer.shutdown();
            db.close();
            System.exit(1);
            return;
        }

        // clean shutdown on Ctrl+C: stop clients first, then timers, then the database
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("Shutting down...");
            server.stop();
            timer.shutdown();
            db.close();
        }, "shutdown"));

        System.out.println("Blackjack server on port " + server.port() + ", database " + dbPath);
        server.start();   // blocks until stop()
    }
}
