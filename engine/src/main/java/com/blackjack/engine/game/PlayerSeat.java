package com.blackjack.engine.game;
import com.blackjack.engine.hand.Hand;
import com.blackjack.engine.card.Card;
import com.blackjack.engine.hand.HandStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Collections;


/** One player's hands and bets within a round. */
public class PlayerSeat {
    private final String playerId;
    private final List<Hand> hands = new ArrayList<>();
    private boolean hasSplit = false;
    private int activeIndex = 0;
    private boolean hasActed = false;


    /** Creates the seat with its first hand holding the player's bet. */
    public PlayerSeat(String playerId, long bet) {
        this.playerId = Objects.requireNonNull(playerId, "playerId must not be null");
        hands.add(new Hand(bet));
    }

    public String playerId() {
        return playerId;
    }

    public List<Hand> hands() {
        return Collections.unmodifiableList(hands); // unmodifiable view
    }

    public Hand currentHand(){
        if (hands.isEmpty()) {
            throw new IllegalStateException("No hands available for player " + playerId);
        }
        if (isDone()){
            return null; // No active hand if all hands are finished
        }
        return hands.get(activeIndex);
    }

    public int activeIndex() {
        return activeIndex;
    }

    public boolean hasSplit() {
        return hasSplit;
    }

    public boolean hasActed() {
        return hasActed;
    }

    public void markActed() {
        hasActed = true;
    }

    public void split(Card forFirst, Card forSecond) {
        if (hasSplit) {
            throw new IllegalStateException("Cannot split twice");
        }
        if (currentHand().isPair() == false) {
            throw new IllegalStateException("Cannot split a hand that is not a pair");
        }
        Hand original = currentHand();
        Hand newHand = original.splitOff();
        original.addCard(forFirst);
        newHand.addCard(forSecond);
        hands.add(newHand);
        hasSplit = true;
    }

    /**
     * Skips past finished hands. Safe to call after every action: if the current hand
     * is still ACTIVE (e.g. after a HIT that didn't bust), it stays the current hand.
     */
    public void advance(){
        while (activeIndex < hands.size() && hands.get(activeIndex).status().isFinished()) {
            activeIndex++;
        }
    }

    public boolean isDone() {
        return activeIndex >= hands.size();
    }

    public long totalWagered() {
        return hands.stream().mapToLong(Hand::bet).sum();
    }

    public void autoStand(){
        for (Hand hand : hands) {
            if (hand.status() == HandStatus.ACTIVE) {
                hand.stand();
            }
        }
        advance(); // every hand is finished now, so this moves past all of them
    }
}
