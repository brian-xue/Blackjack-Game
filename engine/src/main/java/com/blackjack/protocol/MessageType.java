package com.blackjack.protocol;

/** Every message type exchanged between client and server. See implementation.md. */
public enum MessageType {
    REGISTER(Payloads.Credentials.class), 
    LOGIN(Payloads.Credentials.class), 
    CREATE_ROOM(Payloads.Empty.class),
    CREATE_SOLO(Payloads.Empty.class),
    JOIN_ROOM(Payloads.JoinRoom.class),
    LEAVE_ROOM(Payloads.Empty.class),
    START_GAME(Payloads.Empty.class),
    KICK_PLAYER(Payloads.Kick.class),
    PLACE_BET(Payloads.Bet.class),
    ACTION(Payloads.ActionRequest.class),
    PING(Payloads.Empty.class),
    LOGIN_OK(Payloads.LoginOk.class),
    ERROR(Payloads.Error.class),
    TABLE_STATE(TableSnapshot.class),
    ROOM_JOINED(Payloads.RoomJoined.class),
    ROOM_UPDATE(Payloads.RoomUpdate.class),
    YOUR_TURN(Payloads.YourTurn.class),
    ROUND_RESULT(Payloads.RoundResult.class),
    BALANCE(Payloads.Balance.class),
    KICKED(Payloads.Empty.class),
    PONG(Payloads.Empty.class);
    private final Class<?> payloadType;   // Payloads.Empty.class when there is no payload

    MessageType(Class<?> payloadType) {
        this.payloadType = payloadType;
    }

    public Class<?> payloadType() { 
        return payloadType;
     }
}
