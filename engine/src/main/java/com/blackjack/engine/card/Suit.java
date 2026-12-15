package com.blackjack.engine.card;

public enum Suit {
    HEARTS("H"),
    DIAMONDS("D"),
    CLUBS("C"),
    SPADES("S");

    private final String label;

    Suit(String label) {
        this.label = label;
    }

    /** One-letter label: "H", "D", "C" or "S". */
    public String label() {
        return label;
    }

    /** True for Hearts and Diamonds, so the GUI can pick the card color. */
    public boolean isRed() {
        return this == HEARTS || this == DIAMONDS;
    }

    /**
     * Looks up a suit by its one-letter label (case-insensitive).
     *
     * @throws IllegalArgumentException if no suit has that label
     */
    public static Suit fromLabel(String label) {
        for (Suit suit : values()) {
            if (suit.label.equalsIgnoreCase(label)) {
                return suit;
            }
        }
        throw new IllegalArgumentException("Unknown suit label: " + label);
    }

    @Override
    public String toString() {
        return label;
    }
}
