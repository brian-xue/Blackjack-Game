package com.blackjack.server.room;

/** Room states: waiting, betting, playing, dealer turn, settlement. See implementation.md. */
public enum RoomState {
    WAITING, // waiting for players to join

    BETTING, // players are placing bets

    PLAYING, // players are taking turns

    DEALER_TURN, // dealer is taking their turn

    SETTLEMENT; // round is over, pay out chips
    public boolean canJoin() { return this == WAITING || this == BETTING; }
}
