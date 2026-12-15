package com.blackjack.engine.game;

/** Phases a round moves through. See implementation.md. */
public enum RoundPhase {
    BETTING, 
    DEALING, // only last during the deal()
    PLAYER_TURNS, 
    DEALER_TURN, 
    SETTLEMENT, 
    FINISHED
}
