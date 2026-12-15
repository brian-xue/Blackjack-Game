package com.blackjack.engine.card;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Tests for Card, Rank and Suit. */
public class CardTest {
    @Test
    public void testCardCreation() {
        Card card = new Card(Rank.ACE, Suit.HEARTS);
        assertEquals(Suit.HEARTS, card.suit());
        assertEquals(Rank.ACE, card.rank());
        assertThrows(NullPointerException.class, () -> new Card(null, Suit.HEARTS));
        assertThrows(NullPointerException.class, () -> new Card(Rank.ACE, null));
    }

    @Test
    public void testCardToString() {
        Card card = new Card(Rank.KING, Suit.SPADES);
        assertEquals("KS", card.toString());
        assertEquals("10D", new Card(Rank.TEN, Suit.DIAMONDS).label());
    }

    @Test
    public void testValuesAndEquality() {
        assertEquals(1, new Card(Rank.ACE, Suit.CLUBS).value());
        assertEquals(10, new Card(Rank.QUEEN, Suit.CLUBS).value());
        assertTrue(new Card(Rank.ACE, Suit.CLUBS).isAce());
        assertEquals(new Card(Rank.FIVE, Suit.HEARTS), new Card(Rank.FIVE, Suit.HEARTS));
        assertTrue(new Card(Rank.KING, Suit.HEARTS).sameRankAs(new Card(Rank.KING, Suit.SPADES)));
        assertFalse(new Card(Rank.KING, Suit.HEARTS).sameRankAs(new Card(Rank.QUEEN, Suit.HEARTS)));
        assertFalse(new Card(Rank.KING, Suit.HEARTS).sameRankAs(null));
    }

    @Test
    public void testFromLabelRoundTripsEveryCard() {
        for (Suit suit : Suit.values()) {
            for (Rank rank : Rank.values()) {
                Card card = new Card(rank, suit);
                assertEquals(card, Card.fromLabel(card.label()));
            }
        }
        assertEquals(new Card(Rank.ACE, Suit.SPADES), Card.fromLabel("as")); // case-insensitive
    }

    @Test
    public void testFromLabelRejectsBadInput() {
        assertThrows(IllegalArgumentException.class, () -> Card.fromLabel(null));
        assertThrows(IllegalArgumentException.class, () -> Card.fromLabel(""));
        assertThrows(IllegalArgumentException.class, () -> Card.fromLabel("A"));
        assertThrows(IllegalArgumentException.class, () -> Card.fromLabel("1S"));  // no rank "1"
        assertThrows(IllegalArgumentException.class, () -> Card.fromLabel("AX"));  // no suit "X"
        assertThrows(IllegalArgumentException.class, () -> Rank.fromLabel("11"));
        assertThrows(IllegalArgumentException.class, () -> Suit.fromLabel("Z"));
    }

    @Test
    public void testSuitColor() {
        assertTrue(Suit.HEARTS.isRed());
        assertTrue(Suit.DIAMONDS.isRed());
        assertFalse(Suit.CLUBS.isRed());
        assertFalse(Suit.SPADES.isRed());
    }

    @Test
    public void testShoe() {
        Shoe shoe = new Shoe(1); // Create a shoe with 1 deck
        assertEquals(52, shoe.size()); // A single deck has 52 cards

        for (int i = 0; i < 10; i++) {
            assertNotNull(shoe.draw());
        }
        assertEquals(42, shoe.remaining());
        assertEquals(10, shoe.dealtCount());
    }
}
