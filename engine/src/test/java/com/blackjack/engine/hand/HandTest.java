package com.blackjack.engine.hand;

import com.blackjack.engine.card.Card;
import com.blackjack.engine.card.Rank;
import com.blackjack.engine.card.Suit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Tests for hand value, soft aces and bust.*/
public class HandTest {
    @Test
    public void testSoft(){
        Hand hand = new Hand(100);
        hand.addCard(new Card(Rank.ACE, Suit.HEARTS));
        hand.addCard(new Card(Rank.SIX, Suit.CLUBS));
        assertEquals(17, hand.bestValue());
        assertTrue(hand.isSoft());
        hand.addCard(new Card(Rank.TEN, Suit.DIAMONDS));
        assertEquals(17, hand.bestValue());
        assertFalse(hand.isSoft());

    }

    @Test
    public void testValue(){
        Hand hand = new Hand(100);
        hand.addCard(new Card(Rank.ACE, Suit.HEARTS));
        hand.addCard(new Card(Rank.ACE, Suit.CLUBS));
        assertEquals(12, hand.bestValue());
        assertTrue(hand.isSoft());
        hand.addCard(new Card(Rank.NINE, Suit.DIAMONDS));
        assertEquals(21, hand.bestValue());
        assertTrue(hand.isSoft()); // soft 21: one Ace still counts as 11 (11 + 1 + 9)
    }

    @Test
    public void testBust(){
        Hand hand = new Hand(100);
        hand.addCard(new Card(Rank.KING, Suit.HEARTS));
        hand.addCard(new Card(Rank.QUEEN, Suit.CLUBS));
        hand.addCard(new Card(Rank.FIVE, Suit.DIAMONDS));
        assertTrue(hand.isBust());
    }

    @Test
    public void testPair(){
        Hand hand = new Hand(100);
        hand.addCard(new Card(Rank.KING, Suit.HEARTS));
        hand.addCard(new Card(Rank.KING, Suit.CLUBS));
        assertTrue(hand.isPair());
        hand.addCard(new Card(Rank.FIVE, Suit.DIAMONDS));
        assertFalse(hand.isPair());

        hand = new Hand(100);
        hand.addCard(new Card(Rank.KING, Suit.HEARTS));
        hand.addCard(new Card(Rank.QUEEN, Suit.CLUBS));
        assertFalse(hand.isPair());
    }

    @Test
    public void testAddCardFinishedHand(){
        Hand hand = new Hand(100);
        hand.addCard(new Card(Rank.KING, Suit.HEARTS));
        hand.addCard(new Card(Rank.QUEEN, Suit.CLUBS));
        hand.setStatus(HandStatus.STOOD);
        assertThrows(IllegalStateException.class, () -> hand.addCard(new Card(Rank.FIVE, Suit.DIAMONDS)));
    }

    @Test
    public void testDoubleDown(){
        Hand hand = new Hand(100);
        hand.addCard(new Card(Rank.FIVE, Suit.HEARTS));
        hand.addCard(new Card(Rank.SIX, Suit.CLUBS));
        hand.doubleDown();
        assertEquals(200, hand.bet());
        assertTrue(hand.isDoubled());
    }

    @Test
    public void testSplitOff(){
        Hand hand = new Hand(100);
        hand.addCard(new Card(Rank.EIGHT, Suit.HEARTS));
        hand.addCard(new Card(Rank.EIGHT, Suit.CLUBS));
        Hand newHand = hand.splitOff();
        assertEquals(1, hand.cards().size());
        assertEquals(1, newHand.cards().size());
        assertTrue(hand.cards().get(0).sameRankAs(newHand.cards().get(0)));
    }

}
