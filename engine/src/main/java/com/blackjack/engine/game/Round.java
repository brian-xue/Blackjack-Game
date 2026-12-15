package com.blackjack.engine.game;

import com.blackjack.engine.card.*;
import com.blackjack.engine.hand.*;
import com.blackjack.engine.rules.*;
import com.blackjack.protocol.ErrorCode;
import java.util.*;


/** Runs one round of blackjack for one or more seats. See implementation.md. */
public class Round {
    private final Shoe shoe;
    private final RuleBook rules;
    private final DealerPolicy dealerPolicy;
    private final PayoutCalculator payout;
    private final List<String> eligiblePlayers;            // seat order
    private final Map<String, PlayerSeat> seats = new LinkedHashMap<>();  // only players who bet
    private Hand dealer;
    private RoundPhase phase = RoundPhase.BETTING;
    private int currentSeatIndex = 0;
    private List<HandResult> results = List.of();

    // constructor
    public Round(Shoe shoe, List<String> playerIdsInSeatOrder){
        this.shoe = Objects.requireNonNull(shoe, "shoe must not be null");
        this.rules = new RuleBook();
        this.dealerPolicy = new DealerPolicy();
        this.payout = new PayoutCalculator();
        this.eligiblePlayers = List.copyOf(playerIdsInSeatOrder);
    } 

    // private steps
    private void advanceTurn() {
        List<PlayerSeat> seatList = List.copyOf(seats.values());
        while (currentSeatIndex < seatList.size() && seatList.get(currentSeatIndex).isDone()) {
            currentSeatIndex++;
        }
        if (currentSeatIndex == seatList.size()) {
            phase = RoundPhase.DEALER_TURN;
        }
    }

    // methods
    public void placeBet(String playerId, long amount) {
        if (phase != RoundPhase.BETTING) {
            throw new IllegalActionException(ErrorCode.WRONG_PHASE, "Cannot place bets after betting phase");
        }
        if (!eligiblePlayers.contains(playerId)) {
            throw new IllegalActionException(ErrorCode.ACTION_NOT_ALLOWED, "Player " + playerId + " is not eligible to play in this round");
        }
        // player must not have already placed a bet
        if (seats.containsKey(playerId)) {
            throw new IllegalActionException(ErrorCode.ACTION_NOT_ALLOWED, "Player " + playerId + " has already placed a bet");
        }
        if (!RuleBook.isValidBet(amount)) {
            throw new IllegalActionException(ErrorCode.INVALID_BET, "Invalid bet amount: " + amount);
        }
        seats.put(playerId, new PlayerSeat(playerId, amount));
        sortSeatsBySeatOrder();
    }

    /** Bets can arrive in any order, but turns must follow seat order. */
    private void sortSeatsBySeatOrder() {
        Map<String, PlayerSeat> sorted = new LinkedHashMap<>();
        for (String id : eligiblePlayers) {
            if (seats.containsKey(id)) {
                sorted.put(id, seats.get(id));
            }
        }
        seats.clear();
        seats.putAll(sorted);
    }

    public boolean allBetsPlaced() {
        return seats.size() == eligiblePlayers.size();
    }

    public boolean hasAnyBet(){
        return !seats.isEmpty();
    }

    public void deal(){
        if (phase != RoundPhase.BETTING || !hasAnyBet()) {
            throw new IllegalActionException(ErrorCode.WRONG_PHASE, "Cannot deal: not in betting phase or no bets placed");
        }
        // set deal phase
        phase = RoundPhase.DEALING;
        // create dealer hand (Hand rejects bet <= 0, so the dealer gets a dummy bet of 1)
        dealer = new Hand(1);
        // deal two cards to each player hand and dealer
        for (int i = 0; i < 2; i++) {
            for (PlayerSeat seat : seats.values()) {
                Hand hand = seat.currentHand();
                hand.addCard(shoe.draw());
            }
            dealer.addCard(shoe.draw());
        }
        // check for player blackjacks
        for (PlayerSeat seat : seats.values()) {
            Hand hand = seat.currentHand();
            if (hand.isNaturalBlackjack()) {
                hand.setStatus(HandStatus.BLACKJACK);
                seat.advance(); // the hand is finished, so the seat is done
            }
        }
        // check for dealer blackjack
        if (dealer.isNaturalBlackjack()) {
            dealer.setStatus(HandStatus.BLACKJACK);
            phase = RoundPhase.DEALER_TURN; // skip player turns if dealer has blackjack
        } else {
            phase = RoundPhase.PLAYER_TURNS;
            currentSeatIndex = 0; // start with first seat
            advanceTurn(); // advance to first active hand
        }

    }

    public String currentPlayerId() {
        if (phase != RoundPhase.PLAYER_TURNS) {
            return null;
        }
        List<PlayerSeat> seatList = List.copyOf(seats.values());
        if (currentSeatIndex < seatList.size()) {
            return seatList.get(currentSeatIndex).playerId();
        }
        return null;
    }

    public Hand currentHand() {
        if (phase != RoundPhase.PLAYER_TURNS) {
            return null;
        }
        List<PlayerSeat> seatList = List.copyOf(seats.values());
        if (currentSeatIndex < seatList.size()) {
            return seatList.get(currentSeatIndex).currentHand();
        }
        return null;
    }

    public Set<Action> legalActions(String playerId){
        // empty unless it is this player's turn
        if (playerId == null || !playerId.equals(currentPlayerId())) {
            return Set.of();
        }
        PlayerSeat seat = seats.get(playerId);
        return rules.legalActions(seat, seat.currentHand());
    }

    public void apply(String playerId, Action action){
        if (phase != RoundPhase.PLAYER_TURNS) {
            throw new IllegalActionException(ErrorCode.WRONG_PHASE, "Cannot apply actions outside of player turns phase");
        }
        if (playerId == null || !playerId.equals(currentPlayerId())) {
            throw new IllegalActionException(ErrorCode.NOT_YOUR_TURN, "It's not player " + playerId + "'s turn");
        }
        PlayerSeat seat = seats.get(playerId);
        Hand hand = seat.currentHand();
        rules.validate(seat, hand, action);
        switch (action) {
            case HIT -> {
                hand.addCard(shoe.draw());
                if (hand.isBust()) {
                    hand.setStatus(HandStatus.BUST);
                } else if (hand.bestValue() == 21) {
                    hand.setStatus(HandStatus.STOOD);
                }
                break;
            }
            case STAND -> {
                hand.setStatus(HandStatus.STOOD);
                break;
            }
            case DOUBLE_DOWN -> {
                hand.doubleDown();
                hand.addCard(shoe.draw());
                hand.setStatus(HandStatus.DOUBLED);
                break;
            }
            case SPLIT -> {
                seat.split(shoe.draw(), shoe.draw());
                for (Hand h : seat.hands()) {
                    if (h.bestValue() == 21) {
                        h.setStatus(HandStatus.STOOD);
                    }
                }
                break;
            }
            case SURRENDER -> {
                hand.surrender();
                break;
            }
        }
        seat.markActed();
        seat.advance();
        advanceTurn();

    }

    public void forceStand(String playerId){
        // safe in any phase: does nothing outside PLAYER_TURNS
        if (phase != RoundPhase.PLAYER_TURNS) {
            return;
        }
        PlayerSeat seat = seats.get(playerId);
        if (seat == null) {
            return;
        }
        boolean wasTheirTurn = playerId.equals(currentPlayerId());
        seat.autoStand();
        if (wasTheirTurn) {
            advanceTurn();
        }
    }

    public boolean isPlayerTurnsOver(){
        return phase == RoundPhase.DEALER_TURN;
    }

    public void playDealer() {
        if (phase != RoundPhase.DEALER_TURN) {
            throw new IllegalActionException(ErrorCode.WRONG_PHASE, "Cannot play dealer before player turns are over");
        }

        if (dealer.status() != HandStatus.BLACKJACK && anyHandStillLive()) {
            dealerPolicy.playOut(dealer, shoe);
        }

        phase = RoundPhase.SETTLEMENT;
    }

   //True if at least one player hand's result depends on the dealer's cards.
   // Bust, blackjack, and surrender are false.
    private boolean anyHandStillLive() {
        for (PlayerSeat seat : seats.values()) {
            for (Hand hand : seat.hands()) {
                HandStatus s = hand.status();
                if (s != HandStatus.BUST && s != HandStatus.BLACKJACK && !hand.isSurrendered()) {
                    return true;
                }
            }
        }
        return false;
    }

    public List<HandResult> settle() {
        if (phase != RoundPhase.SETTLEMENT) {
            throw new IllegalActionException(ErrorCode.WRONG_PHASE, "Cannot settle before dealer turn is over");
        }
        List<HandResult> results = new ArrayList<>();
        for (PlayerSeat seat : seats.values()){
            for (int i = 0; i < seat.hands().size(); i++) {
                Hand hand = seat.hands().get(i);
                Outcome outcome = payout.outcomeOf(hand, dealer);
                long payback = payout.payback(hand, outcome);
                long netChange = payout.netChange(hand, outcome);
                results.add(new HandResult(seat.playerId(), i, hand.cards(), hand.bet(), outcome, payback, netChange));
                hand.setStatus(HandStatus.SETTLED);
            }
        }
        phase = RoundPhase.FINISHED;
        this.results = List.copyOf(results);
        return this.results;
    }

    // Getters
    public RoundPhase phase() {
        return phase;
    }
    public Hand dealerHand() {
        return dealer;
    }
    public boolean isHoleCardHidden(){
        if (phase == RoundPhase.BETTING || phase == RoundPhase.DEALING || phase == RoundPhase.PLAYER_TURNS) {
            return true;
        }
        return false;
    }
    public Collection<PlayerSeat> seats() {
        return Collections.unmodifiableCollection(seats.values());
    }
    public PlayerSeat seat(String playerId) {
        return seats.get(playerId);
    }
    public List<HandResult> results() {
        return results;
    }
    public boolean hasBet(String playerId) {
        return seats.containsKey(playerId);
    }


        
}
