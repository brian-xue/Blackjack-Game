package com.blackjack.engine.card;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Tests for Shoe: contents, fixed order, cut card and reshuffle. */
public class ShoeTest {

    @Test
    public void multiDeckShoeHasEveryCardOncePerDeck() {
        Shoe shoe = new Shoe(2, new Random(42));
        assertEquals(104, shoe.size());
        int aceOfSpades = 0;
        Set<Card> distinct = new HashSet<>();
        while (shoe.remaining() > 0) {
            Card c = shoe.draw();
            distinct.add(c);
            if (c.equals(new Card(Rank.ACE, Suit.SPADES))) {
                aceOfSpades++;
            }
        }
        assertEquals(52, distinct.size());
        assertEquals(2, aceOfSpades);
    }

    @Test
    public void rejectsBadArguments() {
        assertThrows(IllegalArgumentException.class, () -> new Shoe(0));
        assertThrows(IllegalArgumentException.class, () -> new Shoe(1, null));
        assertThrows(IllegalArgumentException.class, () -> Shoe.ofFixedOrder(List.of()));
        assertThrows(IllegalArgumentException.class, () -> Shoe.ofFixedOrder(null));
    }

    @Test
    public void sameSeedGivesSameOrder() {
        Shoe a = new Shoe(1, new Random(7));
        Shoe b = new Shoe(1, new Random(7));
        for (int i = 0; i < 52; i++) {
            assertEquals(a.draw(), b.draw());
        }
    }

    @Test
    public void fixedOrderDealsInOrderThenRunsOut() {
        Card first = new Card(Rank.TWO, Suit.HEARTS);
        Card second = new Card(Rank.KING, Suit.CLUBS);
        Shoe shoe = Shoe.ofFixedOrder(List.of(first, second));
        assertEquals(first, shoe.draw());
        assertEquals(second, shoe.draw());
        assertEquals(0, shoe.remaining());
        assertThrows(NoSuchElementException.class, shoe::draw);
        assertFalse(shoe.needsReshuffle()); // fixed-order shoes never ask for a reshuffle

        shoe.reshuffle(); // resets to the same order
        assertEquals(first, shoe.draw());
    }

    @Test
    public void needsReshuffleAfterCutCard() {
        Shoe shoe = new Shoe(1, new Random(1));
        int cut = (int) (52 * Shoe.DEFAULT_PENETRATION); // 39
        for (int i = 0; i < cut - 1; i++) {
            shoe.draw();
        }
        assertFalse(shoe.needsReshuffle());
        shoe.draw();
        assertTrue(shoe.needsReshuffle());

        shoe.reshuffle();
        assertEquals(52, shoe.remaining());
        assertEquals(0, shoe.dealtCount());
        assertFalse(shoe.needsReshuffle());
    }
}
