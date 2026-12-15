package com.blackjack.engine.card;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Random;

/**
 * A shoe of one or more 52-card decks that cards are dealt from.
 *
 * <p>Not thread-safe: on the server each room owns its own shoe and only touches it
 * while holding the room lock.
 */
public class Shoe {

    public static final int CARDS_PER_DECK = Rank.values().length * Suit.values().length;

    /** Reshuffle once this fraction of the shoe has been dealt (the "cut card"). */
    public static final double DEFAULT_PENETRATION = 0.75;

    private final List<Card> template;
    private final Random random;
    private final int cutCardPosition;
    private final Deque<Card> cards = new ArrayDeque<>();

    /** A shuffled shoe of {@code numDecks} decks using the given random source. */
    public Shoe(int numDecks, Random random) {
        if (numDecks < 1) {
            throw new IllegalArgumentException("numDecks must be at least 1, got " + numDecks);
        }
        if (random == null) {
            throw new IllegalArgumentException("random must not be null");
        }
        this.template = buildDecks(numDecks);
        this.random = random;
        this.cutCardPosition = (int) (template.size() * DEFAULT_PENETRATION);
        reshuffle();
    }

    /** A shuffled shoe of {@code numDecks} decks with a new random source. */
    public Shoe(int numDecks) {
        this(numDecks, new Random());
    }

    private Shoe(List<Card> fixedOrder) {
        if (fixedOrder == null || fixedOrder.isEmpty()) {
            throw new IllegalArgumentException("fixedOrder must contain at least one card");
        }
        this.template = List.copyOf(fixedOrder);
        this.random = null;
        this.cutCardPosition = template.size(); // unused: needsReshuffle() is always false here
        reshuffle();
    }

    /**
     * A shoe that deals exactly the given cards in the given order, never shuffled.
     * Intended for tests and replaying a known round.
     */
    public static Shoe ofFixedOrder(List<Card> cards) {
        return new Shoe(cards);
    }

    /** Puts every card back and shuffles (fixed-order shoes are just reset). */
    public void reshuffle() {
        List<Card> fresh = new ArrayList<>(template);
        if (random != null) {
            Collections.shuffle(fresh, random);
        }
        cards.clear();
        cards.addAll(fresh);
    }

    /**
     * Deals the next card.
     *
     * @throws NoSuchElementException if the shoe is empty
     */
    public Card draw() {
        Card card = cards.pollFirst();
        if (card == null) {
            throw new NoSuchElementException("Shoe is empty");
        }
        return card;
    }

    public int remaining() {
        return cards.size();
    }

    public int size() {
        return template.size();
    }

    public int dealtCount() {
        return template.size() - cards.size();
    }

    /**
     * True once the cut card has been reached. Callers check this between rounds
     * (never mid-round) and call {@link #reshuffle()} when it returns true.
     */
    public boolean needsReshuffle() {
        if (random == null) {
            return false; // fixed-order shoes are never reshuffled
        }
        return dealtCount() >= cutCardPosition;
    }

    private static List<Card> buildDecks(int numDecks) {
        List<Card> result = new ArrayList<>(numDecks * CARDS_PER_DECK);
        for (int d = 0; d < numDecks; d++) {
            for (Suit suit : Suit.values()) {
                for (Rank rank : Rank.values()) {
                    result.add(new Card(rank, suit));
                }
            }
        }
        return result;
    }
}
