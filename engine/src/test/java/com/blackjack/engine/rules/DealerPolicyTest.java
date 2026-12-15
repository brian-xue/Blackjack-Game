package com.blackjack.engine.rules;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.engine.card.*;
import com.blackjack.engine.hand.*;

import java.util.ArrayList;
import java.util.List;

/** Tests for the dealer's drawing rules. */
public class DealerPolicyTest {

    /** Builds a dealer hand from card labels, e.g. hand("10S", "6H"). */
    private static Hand hand(String... labels) {
        Hand hand = new Hand(1); // the dealer's bet is never used
        for (String label : labels) {
            hand.addCard(Card.fromLabel(label));
        }
        return hand;
    }

    /** A shoe that deals exactly these cards, in this order. */
    private static Shoe shoe(String... labels) {
        List<Card> cards = new ArrayList<>();
        for (String label : labels) {
            cards.add(Card.fromLabel(label));
        }
        return Shoe.ofFixedOrder(cards);
    }

    @Test
    public void testHitsBelow17() {
        DealerPolicy policy = new DealerPolicy();
        assertTrue(policy.shouldHit(hand("10S", "6H")));  // 16
        assertTrue(policy.shouldHit(hand("2S", "3H")));   // 5
        assertTrue(policy.shouldHit(hand("AS", "5H")));   // soft 16
    }

    @Test
    public void testStandsOn17AndAbove() {
        DealerPolicy policy = new DealerPolicy();
        assertFalse(policy.shouldHit(hand("10S", "7H")));  // hard 17
        assertFalse(policy.shouldHit(hand("10S", "8H")));  // 18
        assertFalse(policy.shouldHit(hand("AS", "KH")));   // 21
    }

    @Test
    public void testSoft17DefaultStands() {
        DealerPolicy policy = new DealerPolicy();
        assertFalse(policy.shouldHit(hand("AS", "6H")));   // soft 17
    }

    @Test
    public void testSoft17HitsWhenFlagOn() {
        DealerPolicy policy = new DealerPolicy(true);
        assertTrue(policy.shouldHit(hand("AS", "6H")));    // soft 17: hit
        assertFalse(policy.shouldHit(hand("10S", "7H")));  // hard 17: still stands
        assertFalse(policy.shouldHit(hand("AS", "7H")));   // soft 18: stands
    }

    @Test
    public void testPlayOutDrawsUntil17() {
        DealerPolicy policy = new DealerPolicy();
        Hand dealer = hand("2S", "3H");                    // 5
        Shoe shoe = shoe("4C", "5D", "3S", "KH");          // 9, 14, 17, then stop

        policy.playOut(dealer, shoe);

        assertEquals(17, dealer.bestValue());
        assertEquals(5, dealer.cardCount());
        assertEquals(1, shoe.remaining());                 // the K was never drawn
        assertEquals(HandStatus.STOOD, dealer.status());
    }

    @Test
    public void testPlayOutBust() {
        DealerPolicy policy = new DealerPolicy();
        Hand dealer = hand("10S", "6H");                   // 16
        policy.playOut(dealer, shoe("KC"));                // 26

        assertTrue(dealer.isBust());
        assertEquals(HandStatus.BUST, dealer.status());
    }

    @Test
    public void testPlayOutAlready17DrawsNothing() {
        DealerPolicy policy = new DealerPolicy();
        Hand dealer = hand("10S", "7H");
        Shoe shoe = shoe("5C");

        policy.playOut(dealer, shoe);

        assertEquals(2, dealer.cardCount());
        assertEquals(1, shoe.remaining());
        assertEquals(HandStatus.STOOD, dealer.status());
    }

    @Test
    public void testPlayOutSoft17WithFlag() {
        DealerPolicy policy = new DealerPolicy(true);
        Hand dealer = hand("AS", "6H");                    // soft 17: hits
        Shoe shoe = shoe("KC", "5D");                      // A-6-K = hard 17: stops

        policy.playOut(dealer, shoe);

        assertEquals(17, dealer.bestValue());
        assertFalse(dealer.isSoft());
        assertEquals(3, dealer.cardCount());
        assertEquals(1, shoe.remaining());
        assertEquals(HandStatus.STOOD, dealer.status());
    }
}
