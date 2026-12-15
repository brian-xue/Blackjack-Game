package com.blackjack.server.net;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Accepts TCP connections and hands each one to its own worker thread. */
public class GameServer {
    private static final Logger LOG = Logger.getLogger(GameServer.class.getName());

    @FunctionalInterface
    public interface ClientHandlerFactory {
        ClientHandler create(Socket socket) throws IOException;
    }

    private final ClientHandlerFactory factory;
    private final ServerSocket serverSocket;
    private final ExecutorService pool = Executors.newCachedThreadPool();   // one thread per client
    private final Set<ClientHandler> handlers = ConcurrentHashMap.newKeySet(); // so stop() can close them

    
    public GameServer(int port, ClientHandlerFactory factory) throws IOException {
        this.factory = factory;
        this.serverSocket = new ServerSocket(port);
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    public void start() {
        LOG.info(() -> "GameServer listening on port " + port());
        while (!serverSocket.isClosed()) {
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (SocketException e) {
                break;  
            } catch (IOException e) {
                LOG.log(Level.WARNING, "accept() failed", e);
                continue;
            }
            startHandler(socket);
        }
        LOG.info("GameServer stopped");
    }

    private void startHandler(Socket socket) {
        ClientHandler handler;
        try {
            handler = factory.create(socket);
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, "Could not start a handler for " + socket.getRemoteSocketAddress(), e);
            closeQuietly(socket);
            return;
        }
        handlers.add(handler);
        try {
            pool.submit(() -> {
                try {
                    handler.run();
                } finally {
                    handlers.remove(handler);
                }
            });
        } catch (RuntimeException e) {   // pool already shut down: stop() raced with accept()
            handlers.remove(handler);
            handler.close();
        }
    }

    public void stop() {
        try {
            serverSocket.close();   
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Error closing server socket", e);
        }
        for (ClientHandler h : handlers) {
            h.close();
        }
        pool.shutdownNow();
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
