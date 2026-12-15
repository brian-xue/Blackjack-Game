package com.blackjack.engine.rules;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.engine.game.*;
import com.blackjack.engine.hand.*;
import com.blackjack.engine.card.*;

/** Tests for payouts of every outcome. See implementation.md. */
public class PayoutCalculatorTest {
    @Test
    public void testPayout(){
        PayoutCalculator payoutCalculator = new PayoutCalculator();
        PlayerSeat seat = new PlayerSeat("p1", 200);
        Hand hand = seat.currentHand();
        hand.addCard(new Card(Rank.ACE, Suit.HEARTS));
        hand.addCard(new Card(Rank.KING, Suit.CLUBS));
        hand.setStatus(HandStatus.BLACKJACK);

        assertEquals(500, payoutCalculator.payback(hand, Outcome.BLACKJACK));
        assertEquals(300, payoutCalculator.netChange(hand, Outcome.BLACKJACK));

        hand.setStatus(HandStatus.SURRENDERED);
        assertEquals(100, payoutCalculator.payback(hand, Outcome.SURRENDER));
        assertEquals(-100, payoutCalculator.netChange(hand, Outcome.SURRENDER));
        
        hand.doubleDown();
        assertEquals(800, payoutCalculator.payback(hand, Outcome.WIN));
        assertEquals(400, payoutCalculator.netChange(hand, Outcome.WIN));

        Hand hand2 = new Hand(200);
        hand2.addCard(new Card(Rank.TEN, Suit.HEARTS));
        hand2.addCard(new Card(Rank.TEN, Suit.CLUBS));
        

        Hand splitHand = hand2.splitOff();
        splitHand.addCard(new Card(Rank.ACE, Suit.DIAMONDS));

        Hand dealerHand = new Hand(300);
        dealerHand.addCard(new Card(Rank.NINE, Suit.HEARTS));
        dealerHand.addCard(new Card(Rank.SEVEN, Suit.CLUBS));
        dealerHand.setStatus(HandStatus.STOOD);

        assertEquals(Outcome.WIN, payoutCalculator.outcomeOf(splitHand, dealerHand));
        assertEquals(400, payoutCalculator.payback(splitHand, Outcome.WIN));
        assertEquals(200, payoutCalculator.netChange(splitHand, Outcome.WIN));
        
    }


    @Test
    public void testOutcome(){
        PayoutCalculator payoutCalculator = new PayoutCalculator();
        PlayerSeat seat = new PlayerSeat("p1", 200);
        Hand hand = seat.currentHand();
        hand.addCard(new Card(Rank.ACE, Suit.HEARTS));
        hand.addCard(new Card(Rank.KING, Suit.CLUBS));
        hand.setStatus(HandStatus.BLACKJACK);

        Hand dealerHand = new Hand(300);
        dealerHand.addCard(new Card(Rank.NINE, Suit.HEARTS));
        dealerHand.addCard(new Card(Rank.SEVEN, Suit.CLUBS));
        dealerHand.setStatus(HandStatus.STOOD);

        assertEquals(Outcome.BLACKJACK, payoutCalculator.outcomeOf(hand, dealerHand));

        Hand hand2 = new Hand(200);
        hand2.addCard(new Card(Rank.TEN, Suit.HEARTS));
        hand2.addCard(new Card(Rank.TEN, Suit.CLUBS));
        hand2.surrender(); // sets both the surrendered flag and the status
        assertEquals(HandStatus.SURRENDERED, hand2.status());

        assertEquals(Outcome.SURRENDER, payoutCalculator.outcomeOf(hand2, dealerHand));

        // Player busts even though the dealer also busts: new hands, since a
        // finished hand can't take more cards.
        Hand bustHand = new Hand(200);
        bustHand.addCard(new Card(Rank.TEN, Suit.HEARTS));
        bustHand.addCard(new Card(Rank.TEN, Suit.CLUBS));
        bustHand.addCard(new Card(Rank.TEN, Suit.DIAMONDS));
        bustHand.setStatus(HandStatus.BUST);

        Hand bustDealer = new Hand(300);
        bustDealer.addCard(new Card(Rank.NINE, Suit.HEARTS));
        bustDealer.addCard(new Card(Rank.SEVEN, Suit.CLUBS));
        bustDealer.addCard(new Card(Rank.EIGHT, Suit.DIAMONDS));
        bustDealer.setStatus(HandStatus.BUST);
        assertEquals(Outcome.BUST, payoutCalculator.outcomeOf(bustHand, bustDealer));


        Hand bjdealerHand = new Hand(300);
        bjdealerHand.addCard(new Card(Rank.ACE, Suit.HEARTS));
        bjdealerHand.addCard(new Card(Rank.KING, Suit.CLUBS));
        bjdealerHand.setStatus(HandStatus.BLACKJACK);
        Hand hand3 = new Hand(200);
        hand3.addCard(new Card(Rank.TEN, Suit.HEARTS));
        hand3.addCard(new Card(Rank.TEN, Suit.CLUBS));
        hand3.setStatus(HandStatus.STOOD);
        assertEquals(Outcome.LOSS, payoutCalculator.outcomeOf(hand3, bjdealerHand));

    }

    private static Hand hand(long bet, Rank... ranks) {
        Hand h = new Hand(bet);
        for (Rank r : ranks) {
            h.addCard(new Card(r, Suit.SPADES));
        }
        return h;
    }

    @Test
    public void testPushAndLossAmounts() {
        PayoutCalculator calc = new PayoutCalculator();
        Hand player = hand(100, Rank.TEN, Rank.EIGHT);

        assertEquals(Outcome.PUSH, calc.outcomeOf(player, hand(1, Rank.NINE, Rank.NINE)));
        assertEquals(100, calc.payback(player, Outcome.PUSH));
        assertEquals(0, calc.netChange(player, Outcome.PUSH));

        assertEquals(Outcome.LOSS, calc.outcomeOf(player, hand(1, Rank.TEN, Rank.NINE)));
        assertEquals(0, calc.payback(player, Outcome.LOSS));
        assertEquals(-100, calc.netChange(player, Outcome.LOSS));

        assertEquals(0, calc.payback(player, Outcome.BUST));
        assertEquals(-100, calc.netChange(player, Outcome.BUST));
    }

    @Test
    public void testWinAgainstLowerHandAndBustDealer() {
        PayoutCalculator calc = new PayoutCalculator();
        Hand player = hand(100, Rank.TEN, Rank.NINE);
        assertEquals(Outcome.WIN, calc.outcomeOf(player, hand(1, Rank.TEN, Rank.SEVEN)));
        assertEquals(Outcome.WIN, calc.outcomeOf(player, hand(1, Rank.TEN, Rank.SIX, Rank.KING)));
    }

    @Test
    public void testThreeCard21IsNotBlackjack() {
        PayoutCalculator calc = new PayoutCalculator();
        Hand player = hand(100, Rank.SEVEN, Rank.SEVEN, Rank.SEVEN);
        // 21 against 21: a push, not a 3:2 blackjack
        assertEquals(Outcome.PUSH, calc.outcomeOf(player, hand(1, Rank.TEN, Rank.FIVE, Rank.SIX)));
        // three-card 21 loses to a dealer natural
        assertEquals(Outcome.LOSS, calc.outcomeOf(player, hand(1, Rank.ACE, Rank.KING)));
    }

}


