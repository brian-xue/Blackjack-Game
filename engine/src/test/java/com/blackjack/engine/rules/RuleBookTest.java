package com.blackjack.engine.rules;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.engine.game.PlayerSeat;
import com.blackjack.engine.hand.Hand;
import com.blackjack.engine.card.Card;
import com.blackjack.engine.card.Rank;
import com.blackjack.engine.card.Suit;

/** Tests for legal-action rules. See implementation.md. */
public class RuleBookTest {
    @Test
    public void testFiveRules(){
        PlayerSeat seat = new PlayerSeat("p1", 200);
        Hand hand = seat.currentHand();
        hand.addCard(new Card(Rank.EIGHT, Suit.HEARTS));
        hand.addCard(new Card(Rank.EIGHT, Suit.CLUBS));
        RuleBook ruleBook = new RuleBook();

        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.HIT));
        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.STAND));
        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.DOUBLE_DOWN));
        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.SPLIT));
        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.SURRENDER));

    }

    @Test
    public void testNoSplit(){
        PlayerSeat seat = new PlayerSeat("p1", 200);
        Hand hand = seat.currentHand();
        hand.addCard(new Card(Rank.EIGHT, Suit.HEARTS));
        hand.addCard(new Card(Rank.NINE, Suit.CLUBS));
        RuleBook ruleBook = new RuleBook();

        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.HIT));
        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.STAND));
        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.DOUBLE_DOWN));
        assertFalse(ruleBook.legalActions(seat, hand).contains(Action.SPLIT));
        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.SURRENDER));
    }

    @Test
    public void testAfterHit(){
        PlayerSeat seat = new PlayerSeat("p1", 200);
        Hand hand = seat.currentHand();
        hand.addCard(new Card(Rank.EIGHT, Suit.HEARTS));
        hand.addCard(new Card(Rank.EIGHT, Suit.CLUBS));
        RuleBook ruleBook = new RuleBook();

        // Simulate a hit
        hand.addCard(new Card(Rank.FIVE, Suit.DIAMONDS));
        seat.markActed();

        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.HIT));
        assertTrue(ruleBook.legalActions(seat, hand).contains(Action.STAND));
        assertFalse(ruleBook.legalActions(seat, hand).contains(Action.DOUBLE_DOWN));
        assertFalse(ruleBook.legalActions(seat, hand).contains(Action.SPLIT));
        assertFalse(ruleBook.legalActions(seat, hand).contains(Action.SURRENDER));
    }

    @Test 
    public void testAfterSplit(){
        PlayerSeat seat = new PlayerSeat("p1", 200);
        Hand hand = seat.currentHand();
        hand.addCard(new Card(Rank.EIGHT, Suit.HEARTS));
        hand.addCard(new Card(Rank.EIGHT, Suit.CLUBS));
        RuleBook ruleBook = new RuleBook();

        // Simulate a split
        seat.split(new Card(Rank.FIVE, Suit.DIAMONDS), new Card(Rank.FIVE, Suit.HEARTS));
        Hand newHand = seat.hands().get(1);

        
        assertTrue(ruleBook.legalActions(seat, newHand).contains(Action.HIT));
        assertTrue(ruleBook.legalActions(seat, newHand).contains(Action.STAND));
        assertTrue(ruleBook.legalActions(seat, newHand).contains(Action.DOUBLE_DOWN));
        assertFalse(ruleBook.legalActions(seat, newHand).contains(Action.SPLIT));
        assertFalse(ruleBook.legalActions(seat, newHand).contains(Action.SURRENDER));
    }

    @Test
    public void testFinishedHand(){
        PlayerSeat seat = new PlayerSeat("p1", 200);
        Hand hand = seat.currentHand();
        hand.addCard(new Card(Rank.EIGHT, Suit.HEARTS));
        hand.addCard(new Card(Rank.EIGHT, Suit.CLUBS));
        RuleBook ruleBook = new RuleBook();

        // Simulate a stand
        hand.stand();

        assertTrue(ruleBook.legalActions(seat, hand).isEmpty());
    }

    @Test
    public void testInvalidBet(){
        assertFalse(RuleBook.isValidBet(5)); // below min
        assertFalse(RuleBook.isValidBet(501)); // above max
        assertFalse(RuleBook.isValidBet(11)); // odd number
        assertTrue(RuleBook.isValidBet(10)); // valid
        assertTrue(RuleBook.isValidBet(500)); // valid
    }
}
