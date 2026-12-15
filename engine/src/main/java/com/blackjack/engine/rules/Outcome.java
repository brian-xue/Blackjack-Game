package com.blackjack.engine.rules;

/** Settlement result of a hand. See implementation.md. */
public enum Outcome {
    BLACKJACK, // Player has a blackjack
    WIN, // Player wins the hand
    PUSH, // Player ties with the dealer
    LOSS, // Player loses the hand
    BUST, // Player busts the hand
    SURRENDER; // Player surrenders the hand


    public long payback(long bet){
        return switch (this) {
            case BLACKJACK -> bet * 5 / 2; // 3:2 payout
            case WIN -> bet*2; // 1:1 payout
            case PUSH -> bet; // tie, return bet
            case LOSS, BUST -> 0; // lose the bet
            case SURRENDER -> bet/2; // lose half the bet
        };
    }
}
