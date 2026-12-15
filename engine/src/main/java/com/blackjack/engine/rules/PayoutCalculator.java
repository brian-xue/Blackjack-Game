package com.blackjack.engine.rules;
import com.blackjack.engine.hand.Hand;
import com.blackjack.engine.hand.HandStatus;

/** Computes the chip result of a settled hand.*/
public class PayoutCalculator {

    public Outcome outcomeOf(Hand player, Hand dealer){
        if(player.isSurrendered()){
            return Outcome.SURRENDER;
        }
        if(player.isBust()){
            return Outcome.BUST;
        }
        if (player.isNaturalBlackjack()){
            if (dealer.isNaturalBlackjack()) {
                return Outcome.PUSH;
            } else {
                return Outcome.BLACKJACK;
            }
        }
        if (dealer.isNaturalBlackjack()){
            return Outcome.LOSS;
        }
        if (dealer.isBust()){
            return Outcome.WIN;
        }
        int playerValue = player.bestValue();
        int dealerValue = dealer.bestValue();
        switch (Integer.compare(playerValue, dealerValue)) {
            case 1 -> { return Outcome.WIN; }
            case 0 -> { return Outcome.PUSH; }
            case -1 -> { return Outcome.LOSS; }
        }
        throw new IllegalStateException("Unexpected comparison result");

    }

    public long payback(Hand player, Outcome outcome) {
        return outcome.payback(player.bet());
    }   

    public long netChange(Hand player, Outcome outcome) {
        return payback(player, outcome) - player.bet();
    } 
}
