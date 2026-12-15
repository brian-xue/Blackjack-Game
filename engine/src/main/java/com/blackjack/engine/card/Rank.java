package com.blackjack.engine.card;

public enum Rank {
    TWO(2, "2"),
    THREE(3, "3"),
    FOUR(4, "4"),
    FIVE(5, "5"),
    SIX(6, "6"),
    SEVEN(7, "7"),
    EIGHT(8, "8"),
    NINE(9, "9"),
    TEN(10, "10"),
    JACK(10, "J"),
    QUEEN(10, "Q"),
    KING(10, "K"),
    ACE(1, "A");

    /** Extra points an Ace adds when it is counted as 11 instead of 1. */
    public static final int ACE_BONUS = 10;

    private final int baseValue;
    private final String label;

    Rank(int baseValue, String label) {
        this.baseValue = baseValue;
        this.label = label;
    }

    /** Points this rank is worth, with an Ace counted as 1. */
    public int baseValue() {
        return baseValue;
    }

    /** Short display label, e.g. "2", "10", "J", "A". */
    public String label() {
        return label;
    }

    public boolean isAce() {
        return this == ACE;
    }

    /** True for Jack, Queen and King. */
    public boolean isFaceCard() {
        return this == JACK || this == QUEEN || this == KING;
    }

    /**
     * Looks up a rank by its display label (case-insensitive), e.g. when decoding
     * a card sent over the network.
     *
     * @throws IllegalArgumentException if no rank has that label
     */
    public static Rank fromLabel(String label) {
        for (Rank rank : values()) {
            if (rank.label.equalsIgnoreCase(label)) {
                return rank;
            }
        }
        throw new IllegalArgumentException("Unknown rank label: " + label);
    }

    @Override
    public String toString() {
        return label;
    }
}
