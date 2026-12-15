package com.blackjack.engine.hand;

import com.blackjack.engine.card.Card;
import com.blackjack.engine.card.Rank;

import java.util.ArrayList;
import java.util.List;

/** One hand of cards with its bet, value and status. See implementation.md. */
public class Hand {
    private final List<Card> cards = new ArrayList<>();
    private long bet;

    // flags
    private boolean fromSplit;
    private boolean doubled;
    private boolean surrendered;

    private HandStatus status = HandStatus.ACTIVE;

    public Hand(long bet) {
        if (bet <= 0) {
            throw new IllegalArgumentException("Bet must be positive, got " + bet);
        }
        this.bet = bet;
    }

    /** Only splitOff() creates split hands. */
    private Hand(long bet, boolean fromSplit) {
        this(bet);
        this.fromSplit = fromSplit;
    }

    public void addCard(Card card) {
        if (card == null) {
            throw new IllegalArgumentException("card must not be null");
        }
        if (status.isFinished()) {
            throw new IllegalStateException("Cannot add card to finished hand: " + status);
        }
        cards.add(card);
    }
    // Getters
    public List<Card> cards() {
        return List.copyOf(cards);
    }

    public int cardCount() {
        return cards.size();
    }

    public long bet() {
        return bet;
    }

    public HandStatus status() {
        return status;
    }

    public void setStatus(HandStatus status) {
        this.status = status;
    }

    public int bestValue(){
        int hard = hardValue();
        return isSoft() ? hard + Rank.ACE_BONUS : hard;
    }

    public boolean isSoft(){
        return hasAce() && hardValue() + Rank.ACE_BONUS <= 21;
    }

    public boolean isPair(){
        return cards.size() == 2 && cards.get(0).sameRankAs(cards.get(1));
    }

    public void doubleDown(){
        if (cards.size() != 2) {
            throw new IllegalStateException("Can only double down on a hand with exactly 2 cards");
        }
        this.bet *= 2;
        this.doubled = true;
    }

    public void stand(){
        this.status = HandStatus.STOOD;
    }

    public void surrender(){
        this.surrendered = true;
        this.status = HandStatus.SURRENDERED;
    }

    private int hardValue() {
        int value = 0;
        for (Card card : cards) {
            value += card.value();
        }
        return value;
    }

    private boolean hasAce() {
        for (Card card : cards) {
            if (card.isAce()) {
                return true;
            }
        }
        return false;
    }

    public boolean isBust(){
        
        return bestValue() > 21;
    }

    public Hand splitOff(){
        if (!isPair()) {
            throw new IllegalStateException("Cannot split a hand that is not a pair");
        }
        if (fromSplit) {
            throw new IllegalStateException("Cannot split a hand that was already split");
        }
        Card cardToSplit = cards.remove(1);
        Hand newHand = new Hand(bet, true);
        newHand.addCard(cardToSplit);
        this.fromSplit = true;
        return newHand;
    }

    public boolean isNaturalBlackjack(){
        if (fromSplit || doubled || surrendered) {
            return false;
        }
        return cards.size() == 2 && bestValue() == 21;
    }

    public boolean isFromSplit() {
        return fromSplit;
    }

    public boolean isDoubled() {
        return doubled;
    }

    public boolean isSurrendered() {
        return surrendered;
    }

}
