package com.blackjack.engine.card;

import java.util.Objects;

/**
 * An immutable playing card. As a record it gets equals/hashCode for free,
 * so two cards are equal when both rank and suit match.
 */
public record Card(Rank rank, Suit suit) {

    public Card {
        Objects.requireNonNull(rank, "rank");
        Objects.requireNonNull(suit, "suit");
    }

    /** Points this card is worth, with an Ace counted as 1. */
    public int value() {
        return rank.baseValue();
    }

    public boolean isAce() {
        return rank.isAce();
    }

    /** True when both cards have the same rank (K-K yes, K-Q no). Used for split checks. */
    public boolean sameRankAs(Card other) {
        return other != null && rank == other.rank;
    }

    /** Short label: rank then suit, e.g. "KH", "10S", "AD". */
    public String label() {
        return rank.label() + suit.label();
    }

    /**
     * Parses a label produced by {@link #label()}, e.g. when decoding a network message.
     * The last character is the suit and everything before it is the rank.
     *
     * @throws IllegalArgumentException if the label is malformed
     */
    public static Card fromLabel(String label) {
        if (label == null || label.length() < 2) {
            throw new IllegalArgumentException("Invalid card label: " + label);
        }
        int split = label.length() - 1;
        Rank rank = Rank.fromLabel(label.substring(0, split));
        Suit suit = Suit.fromLabel(label.substring(split));
        return new Card(rank, suit);
    }

    @Override
    public String toString() {
        return label();
    }
}
