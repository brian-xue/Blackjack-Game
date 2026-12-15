package com.blackjack.server.room;

import com.blackjack.protocol.Message;

/** A connected player, so Room can be tested without sockets*/
public interface PlayerConnection {
    long accountId();
    String username();
    void send(Message message);     // must be safe to call from any thread
    boolean isOpen();

    /** Called by Room when this player is removed (e.g. kicked), so the connection forgets the room. */
    default void leftRoom() {}
}
