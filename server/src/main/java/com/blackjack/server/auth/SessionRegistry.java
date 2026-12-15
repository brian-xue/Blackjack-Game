package com.blackjack.server.auth;

import com.blackjack.server.room.PlayerConnection;
import java.util.concurrent.ConcurrentHashMap;

/** Tracks which accounts are currently logged in. */
public class SessionRegistry {

    private final ConcurrentHashMap<Long, PlayerConnection> online = new ConcurrentHashMap<>();
    public boolean tryLogin(long accountId, PlayerConnection conn) {
        return online.putIfAbsent(accountId, conn) == null;
    }  
    public void logout(long accountId, PlayerConnection conn) {
        online.remove(accountId, conn);
    }      
    public boolean isOnline(long accountId) {
        return online.containsKey(accountId);
    }
}
