package com.blackjack.engine.rules;

import com.blackjack.engine.game.IllegalActionException;
import com.blackjack.protocol.ErrorCode;
import com.blackjack.engine.game.PlayerSeat;
import com.blackjack.engine.hand.Hand;
import com.blackjack.engine.hand.HandStatus;
import java.util.EnumSet;
import java.util.Set;


/** Which actions are legal for a hand right now. */
public class RuleBook {
    public static final long MIN_BET = 10, MAX_BET = 500;

    public Set<Action> legalActions(PlayerSeat seat, Hand hand) {
        if (hand == null || hand.status()!= HandStatus.ACTIVE) {
            return EnumSet.noneOf(Action.class); // No actions allowed for finished hands
        }

        Set<Action> actions = EnumSet.noneOf(Action.class);
        actions.add(Action.HIT);
        actions.add(Action.STAND);

        if (hand.cardCount()==2 && !hand.isDoubled()) {
            actions.add(Action.DOUBLE_DOWN);
        }

        if (!seat.hasActed()&&!seat.hasSplit() && hand.isPair()) {
            actions.add(Action.SPLIT);
        }

        if (!seat.hasActed() && !seat.hasSplit() && hand.cardCount()==2) {
            actions.add(Action.SURRENDER);
        }
        return actions;
    }


    public void validate(PlayerSeat seat, Hand hand, Action action) {
        Set<Action> legal = legalActions(seat, hand);
        if (!legal.contains(action)) {
            throw new IllegalActionException(ErrorCode.ACTION_NOT_ALLOWED, "Illegal action " + action + " for hand " + hand + " and seat " + seat);
        }
    }

    public static boolean isValidBet(long amount){
        return amount >= MIN_BET && amount <= MAX_BET && amount %2 == 0;
    }

}
