package com.blackjack.engine.rules;

import com.blackjack.engine.card.*;
import com.blackjack.engine.hand.*;


/** Automated dealer drawing rules. */
public class DealerPolicy {

    private boolean hitSoft17;
    public DealerPolicy()     {
        
    }                 // stands on soft 17
    public DealerPolicy(boolean hitSoft17) {
        this.hitSoft17 = hitSoft17;
    }
    public boolean shouldHit(Hand dealer) {
        if (dealer.bestValue() < 17) {
            return true;
        } else if (dealer.bestValue() == 17 && dealer.isSoft() && hitSoft17) {
            return true;
        }
        return false;
    }
    public void playOut(Hand dealer, Shoe shoe) {
        while (shouldHit(dealer)) {
            dealer.addCard(shoe.draw());
        }
        if (dealer.isBust()) {
            dealer.setStatus(HandStatus.BUST);
        } else {
            dealer.setStatus(HandStatus.STOOD);
        }
    }

}
