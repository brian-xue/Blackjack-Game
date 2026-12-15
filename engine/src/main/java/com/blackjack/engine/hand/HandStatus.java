package com.blackjack.engine.hand;

/** Lifecycle of a single hand */
public enum HandStatus {
    ACTIVE("Active"), // Hand is still in play

    STOOD("Stood"), // Player has chosen to stand, no more cards will be drawn

    BUST("Bust"), // Hand value exceeds 21, player loses

    DOUBLED("Doubled"), // finished after one card

    SURRENDERED("Surrendered"), // Player has surrendered the hand, losing half the bet

    BLACKJACK("Blackjack"), // Hand is a blackjack (Ace + 10-value card)

    SETTLED("Settled"); // Hand has been settled, either won, lost, or pushed

    private final String label;

    HandStatus(String label) {
        this.label = label;
    }

    public boolean isFinished() {
        return this != ACTIVE;
    }

    @Override
    public String toString() {
        return label;
    }
}
