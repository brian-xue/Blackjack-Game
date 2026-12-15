package com.blackjack.engine.game;

import static org.junit.jupiter.api.Assertions.*;

import com.blackjack.engine.card.*;
import com.blackjack.engine.hand.*;
import com.blackjack.engine.rules.*;
import com.blackjack.protocol.ErrorCode;
import java.util.*;
import org.junit.jupiter.api.Test;

/**
 * Tests for a full round with a fixed shoe. See implementation.md.
 *
 * Deal order: card 1 to every seat (in seat order), dealer up card, card 2 to every seat,
 * dealer hole card, then any hits. Each shoe holds exactly the cards the round needs, so an
 * extra draw would throw NoSuchElementException and fail the test.
 */
public class RoundTest {

    // ---- helpers ----

    private static Shoe shoe(Rank... ranks) {
        List<Card> cards = new ArrayList<>();
        for (Rank r : ranks) {
            cards.add(new Card(r, Suit.SPADES));
        }
        return Shoe.ofFixedOrder(cards);
    }

    /** A one-player round with a 100 bet, already dealt. */
    private static Round soloDealt(Rank... ranks) {
        Round round = new Round(shoe(ranks), List.of("p1"));
        round.placeBet("p1", 100);
        round.deal();
        return round;
    }

    private static void assertCode(ErrorCode expected, Runnable action) {
        IllegalActionException e = assertThrows(IllegalActionException.class, action::run);
        assertEquals(expected, e.code());
    }

    // ---- full rounds ----

    @Test
    public void playerStandsDealerHitsTo21PlayerLoses() {
        // p 10, d 10, p 7, d 6, then the dealer hits a 5
        Round round = soloDealt(Rank.TEN, Rank.TEN, Rank.SEVEN, Rank.SIX, Rank.FIVE);
        assertEquals(RoundPhase.PLAYER_TURNS, round.phase());
        assertEquals("p1", round.currentPlayerId());

        round.apply("p1", Action.STAND);
        assertTrue(round.isPlayerTurnsOver());

        round.playDealer();
        assertEquals(RoundPhase.SETTLEMENT, round.phase());
        assertEquals(21, round.dealerHand().bestValue());
        assertEquals(3, round.dealerHand().cardCount());

        List<HandResult> results = round.settle();
        assertEquals(RoundPhase.FINISHED, round.phase());
        assertEquals(1, results.size());
        HandResult r = results.get(0);
        assertEquals("p1", r.playerId());
        assertEquals(0, r.handIndex());
        assertEquals(Outcome.LOSS, r.outcome());
        assertEquals(0, r.payback());
        assertEquals(-100, r.netChange());
        assertEquals(results, round.results());
        assertEquals(HandStatus.SETTLED, round.seat("p1").hands().get(0).status());
    }

    @Test
    public void playerWinsWhenDealerBusts() {
        // p 10-8 stands, dealer 10-6 hits a K and busts
        Round round = soloDealt(Rank.TEN, Rank.TEN, Rank.EIGHT, Rank.SIX, Rank.KING);
        round.apply("p1", Action.STAND);
        round.playDealer();
        assertTrue(round.dealerHand().isBust());
        assertEquals(HandStatus.BUST, round.dealerHand().status());

        HandResult r = round.settle().get(0);
        assertEquals(Outcome.WIN, r.outcome());
        assertEquals(200, r.payback());
        assertEquals(100, r.netChange());
    }

    @Test
    public void playerNaturalSkipsStraightToDealerTurn() {
        // p A, d 10, p K, d 7: player has blackjack, dealer 17 stands
        Round round = soloDealt(Rank.ACE, Rank.TEN, Rank.KING, Rank.SEVEN);
        assertEquals(RoundPhase.DEALER_TURN, round.phase());
        assertNull(round.currentPlayerId());
        assertEquals(HandStatus.BLACKJACK, round.seat("p1").hands().get(0).status());

        round.playDealer();
        HandResult r = round.settle().get(0);
        assertEquals(Outcome.BLACKJACK, r.outcome());
        assertEquals(250, r.payback());
        assertEquals(150, r.netChange());
    }

    @Test
    public void dealerDoesNotDrawWhenOnlyBlackjacksAreLeft() {
        // p A, d 10, p K, d 6: dealer has 16 but the only hand is a blackjack
        Round round = soloDealt(Rank.ACE, Rank.TEN, Rank.KING, Rank.SIX);
        round.playDealer(); // the shoe is empty, so a draw here would throw
        assertEquals(2, round.dealerHand().cardCount());
        assertEquals(Outcome.BLACKJACK, round.settle().get(0).outcome());
    }

    @Test
    public void dealerStillDrawsWhenABlackjackSitsNextToALiveHand() {
        // A 10, B A, d 10, A 8, B K, d 6, then the dealer hits a 2 → 18
        Round round = new Round(shoe(Rank.TEN, Rank.ACE, Rank.TEN, Rank.EIGHT, Rank.KING, Rank.SIX, Rank.TWO),
                                List.of("A", "B"));
        round.placeBet("A", 100);
        round.placeBet("B", 100);
        round.deal();
        assertEquals("A", round.currentPlayerId()); // B's natural is already finished
        round.apply("A", Action.STAND);
        round.playDealer();
        assertEquals(18, round.dealerHand().bestValue());
        List<HandResult> results = round.settle();
        assertEquals(Outcome.PUSH, results.get(0).outcome());
        assertEquals(Outcome.BLACKJACK, results.get(1).outcome());
    }

    @Test
    public void dealerNaturalSkipsPlayerTurns() {
        // p 10, d A, p 9, d K: dealer blackjack
        Round round = soloDealt(Rank.TEN, Rank.ACE, Rank.NINE, Rank.KING);
        assertEquals(RoundPhase.DEALER_TURN, round.phase());
        assertNull(round.currentPlayerId());
        assertEquals(HandStatus.BLACKJACK, round.dealerHand().status());
        assertCode(ErrorCode.WRONG_PHASE, () -> round.apply("p1", Action.HIT));

        round.playDealer(); // must not draw (the shoe is empty)
        assertEquals(HandStatus.BLACKJACK, round.dealerHand().status());
        assertEquals(2, round.dealerHand().cardCount());

        HandResult r = round.settle().get(0);
        assertEquals(Outcome.LOSS, r.outcome());
        assertEquals(-100, r.netChange());
    }

    @Test
    public void playerNaturalAgainstDealerNaturalPushes() {
        Round round = soloDealt(Rank.ACE, Rank.ACE, Rank.KING, Rank.QUEEN);
        assertEquals(RoundPhase.DEALER_TURN, round.phase());
        round.playDealer();
        HandResult r = round.settle().get(0);
        assertEquals(Outcome.PUSH, r.outcome());
        assertEquals(100, r.payback());
        assertEquals(0, r.netChange());
    }

    // ---- player actions ----

    @Test
    public void hitToBustEndsTurnAndDealerDoesNotDraw() {
        // p 10-6 hits a K (26), dealer 10-5 would have to hit but every hand is bust
        Round round = soloDealt(Rank.TEN, Rank.TEN, Rank.SIX, Rank.FIVE, Rank.KING);
        round.apply("p1", Action.HIT);
        Hand hand = round.seat("p1").hands().get(0);
        assertEquals(HandStatus.BUST, hand.status());
        assertTrue(round.isPlayerTurnsOver());

        round.playDealer(); // the shoe is empty, so a draw here would throw
        assertEquals(2, round.dealerHand().cardCount());
        assertEquals(Outcome.BUST, round.settle().get(0).outcome());
    }

    @Test
    public void hitThatKeepsHandUnder21KeepsTheTurn() {
        Round round = soloDealt(Rank.TWO, Rank.TEN, Rank.THREE, Rank.SEVEN, Rank.FOUR);
        round.apply("p1", Action.HIT);
        assertEquals("p1", round.currentPlayerId());
        assertEquals(EnumSet.of(Action.HIT, Action.STAND), EnumSet.copyOf(round.legalActions("p1")));
    }

    @Test
    public void hitTo21AutoStands() {
        // p 10-5 hits a 6 → 21
        Round round = soloDealt(Rank.TEN, Rank.TEN, Rank.FIVE, Rank.SEVEN, Rank.SIX);
        round.apply("p1", Action.HIT);
        assertEquals(HandStatus.STOOD, round.seat("p1").hands().get(0).status());
        assertTrue(round.isPlayerTurnsOver());
    }

    @Test
    public void doubleDownDoublesBetTakesOneCardAndEndsTurn() {
        // p 5-6 doubles and gets a 10 → 21, dealer 10-7 stands
        Round round = soloDealt(Rank.FIVE, Rank.TEN, Rank.SIX, Rank.SEVEN, Rank.TEN);
        round.apply("p1", Action.DOUBLE_DOWN);
        Hand hand = round.seat("p1").hands().get(0);
        assertEquals(200, hand.bet());
        assertEquals(3, hand.cardCount());
        assertEquals(HandStatus.DOUBLED, hand.status());
        assertTrue(round.isPlayerTurnsOver());

        round.playDealer();
        HandResult r = round.settle().get(0);
        assertEquals(Outcome.WIN, r.outcome());
        assertEquals(400, r.payback());
        assertEquals(200, r.netChange());
    }

    @Test
    public void surrenderReturnsHalfAndDealerDoesNotDraw() {
        // dealer 10-5 would have to hit, but the only hand surrendered
        Round round = soloDealt(Rank.TEN, Rank.TEN, Rank.SIX, Rank.FIVE);
        round.apply("p1", Action.SURRENDER);
        assertTrue(round.isPlayerTurnsOver());

        round.playDealer();
        assertEquals(2, round.dealerHand().cardCount());
        HandResult r = round.settle().get(0);
        assertEquals(Outcome.SURRENDER, r.outcome());
        assertEquals(50, r.payback());
        assertEquals(-50, r.netChange());
    }

    @Test
    public void splitPlaysEachHalfThenMovesToNextSeat() {
        // A 8, B 10, d 10, A 8, B 7, d 7 (dealer 17), then split cards 3 and 2
        Round round = new Round(shoe(Rank.EIGHT, Rank.TEN, Rank.TEN, Rank.EIGHT, Rank.SEVEN, Rank.SEVEN,
                                     Rank.THREE, Rank.TWO), List.of("A", "B"));
        round.placeBet("A", 100);
        round.placeBet("B", 100);
        round.deal();

        assertEquals("A", round.currentPlayerId());
        assertTrue(round.legalActions("A").contains(Action.SPLIT));
        round.apply("A", Action.SPLIT);

        PlayerSeat a = round.seat("A");
        assertEquals(2, a.hands().size());
        assertEquals(11, a.hands().get(0).bestValue()); // 8 + 3
        assertEquals(10, a.hands().get(1).bestValue()); // 8 + 2
        assertEquals(200, a.totalWagered());

        // still A's turn, on the first half; no more split or surrender
        assertEquals("A", round.currentPlayerId());
        assertSame(a.hands().get(0), round.currentHand());
        Set<Action> legal = round.legalActions("A");
        assertFalse(legal.contains(Action.SPLIT));
        assertFalse(legal.contains(Action.SURRENDER));
        assertTrue(legal.contains(Action.DOUBLE_DOWN));

        round.apply("A", Action.STAND);
        assertEquals("A", round.currentPlayerId());
        assertSame(a.hands().get(1), round.currentHand());

        round.apply("A", Action.STAND);
        assertEquals("B", round.currentPlayerId());

        round.apply("B", Action.STAND);
        assertTrue(round.isPlayerTurnsOver());

        round.playDealer();
        List<HandResult> results = round.settle();
        assertEquals(3, results.size());
        assertEquals("A", results.get(0).playerId());
        assertEquals(0, results.get(0).handIndex());
        assertEquals(Outcome.LOSS, results.get(0).outcome());
        assertEquals("A", results.get(1).playerId());
        assertEquals(1, results.get(1).handIndex());
        assertEquals(Outcome.LOSS, results.get(1).outcome());
        assertEquals("B", results.get(2).playerId());
        assertEquals(Outcome.PUSH, results.get(2).outcome());
    }

    @Test
    public void splitHalfThatMakes21IsStoodAndPaysOneToOne() {
        // p K-K splits, halves get A (21) and 9 (19); dealer 10-8
        Round round = soloDealt(Rank.KING, Rank.TEN, Rank.KING, Rank.EIGHT, Rank.ACE, Rank.NINE);
        round.apply("p1", Action.SPLIT);
        PlayerSeat seat = round.seat("p1");
        assertEquals(HandStatus.STOOD, seat.hands().get(0).status());
        assertSame(seat.hands().get(1), round.currentHand()); // skipped to the second half

        round.apply("p1", Action.STAND);
        round.playDealer();
        List<HandResult> results = round.settle();
        assertEquals(Outcome.WIN, results.get(0).outcome()); // not BLACKJACK
        assertEquals(200, results.get(0).payback());
        assertEquals(Outcome.WIN, results.get(1).outcome());
    }

    // ---- turn order and errors ----

    @Test
    public void twoPlayersTurnGoesSeat1ThenSeat2ThenDealer() {
        // A 10, B 10, d 10, A 7, B 8, d 7
        Round round = new Round(shoe(Rank.TEN, Rank.TEN, Rank.TEN, Rank.SEVEN, Rank.EIGHT, Rank.SEVEN),
                                List.of("A", "B"));
        // bets arrive out of seat order; turns must still follow seat order
        round.placeBet("B", 50);
        round.placeBet("A", 100);
        assertTrue(round.allBetsPlaced());
        round.deal();

        assertEquals(17, round.seat("A").hands().get(0).bestValue());
        assertEquals(18, round.seat("B").hands().get(0).bestValue());

        assertEquals("A", round.currentPlayerId());
        assertTrue(round.legalActions("B").isEmpty()); // not B's turn yet
        round.apply("A", Action.STAND);
        assertEquals("B", round.currentPlayerId());
        round.apply("B", Action.STAND);
        assertNull(round.currentPlayerId());
        assertEquals(RoundPhase.DEALER_TURN, round.phase());
    }

    @Test
    public void playerWhoDidNotBetIsSkipped() {
        Round round = new Round(shoe(Rank.TEN, Rank.TEN, Rank.SEVEN, Rank.SEVEN), List.of("A", "B"));
        round.placeBet("B", 100);
        assertFalse(round.allBetsPlaced());
        assertTrue(round.hasAnyBet());
        round.deal();

        assertFalse(round.hasBet("A"));
        assertEquals("B", round.currentPlayerId());
        assertCode(ErrorCode.NOT_YOUR_TURN, () -> round.apply("A", Action.STAND));
    }

    @Test
    public void applyByWrongPlayerIsRejectedAndRoundUnchanged() {
        Round round = new Round(shoe(Rank.TEN, Rank.TEN, Rank.TEN, Rank.SEVEN, Rank.EIGHT, Rank.SEVEN),
                                List.of("A", "B"));
        round.placeBet("A", 100);
        round.placeBet("B", 100);
        round.deal();

        assertCode(ErrorCode.NOT_YOUR_TURN, () -> round.apply("B", Action.STAND));
        assertEquals("A", round.currentPlayerId());
        assertEquals(HandStatus.ACTIVE, round.seat("B").hands().get(0).status());
    }

    @Test
    public void applyInBettingIsWrongPhase() {
        Round round = new Round(shoe(Rank.TEN), List.of("p1"));
        round.placeBet("p1", 100);
        assertCode(ErrorCode.WRONG_PHASE, () -> round.apply("p1", Action.HIT));
    }

    @Test
    public void illegalActionIsRejected() {
        // 10-7 is not a pair
        Round round = soloDealt(Rank.TEN, Rank.TEN, Rank.SEVEN, Rank.SEVEN);
        assertCode(ErrorCode.ACTION_NOT_ALLOWED, () -> round.apply("p1", Action.SPLIT));
        assertEquals("p1", round.currentPlayerId());
    }

    @Test
    public void forceStandOnCurrentPlayerMovesTurnOn() {
        Round round = new Round(shoe(Rank.TEN, Rank.TEN, Rank.TEN, Rank.SEVEN, Rank.EIGHT, Rank.SEVEN),
                                List.of("A", "B"));
        round.placeBet("A", 100);
        round.placeBet("B", 100);
        round.deal();

        round.forceStand("A");
        assertEquals(HandStatus.STOOD, round.seat("A").hands().get(0).status());
        assertEquals("B", round.currentPlayerId());

        round.forceStand("B");
        assertTrue(round.isPlayerTurnsOver());

        // the round still settles normally
        round.playDealer();
        assertEquals(2, round.settle().size());
    }

    @Test
    public void forceStandOnWaitingPlayerKeepsCurrentTurn() {
        Round round = new Round(shoe(Rank.TEN, Rank.TEN, Rank.TEN, Rank.SEVEN, Rank.EIGHT, Rank.SEVEN),
                                List.of("A", "B"));
        round.placeBet("A", 100);
        round.placeBet("B", 100);
        round.deal();

        round.forceStand("B");
        assertEquals("A", round.currentPlayerId());
        round.apply("A", Action.STAND);
        assertTrue(round.isPlayerTurnsOver()); // B's seat is already done
    }

    @Test
    public void forceStandOutsidePlayerTurnsDoesNothing() {
        Round round = new Round(shoe(Rank.TEN), List.of("p1"));
        round.placeBet("p1", 100);
        assertDoesNotThrow(() -> round.forceStand("p1"));
        assertDoesNotThrow(() -> round.forceStand("nobody"));
        assertEquals(RoundPhase.BETTING, round.phase());
    }

    // ---- betting and phase checks ----

    @Test
    public void invalidBetsAreRejected() {
        Round round = new Round(shoe(Rank.TEN), List.of("p1"));
        assertCode(ErrorCode.INVALID_BET, () -> round.placeBet("p1", 5));    // below minimum
        assertCode(ErrorCode.INVALID_BET, () -> round.placeBet("p1", 101));  // odd
        assertCode(ErrorCode.INVALID_BET, () -> round.placeBet("p1", 1000)); // above maximum
        assertCode(ErrorCode.ACTION_NOT_ALLOWED, () -> round.placeBet("stranger", 100));
        round.placeBet("p1", 100);
        assertCode(ErrorCode.ACTION_NOT_ALLOWED, () -> round.placeBet("p1", 100)); // twice
    }

    @Test
    public void cannotDealWithoutBetsOrBetAfterDeal() {
        Round round = new Round(shoe(Rank.TEN, Rank.TEN, Rank.SEVEN, Rank.SEVEN), List.of("p1", "p2"));
        assertCode(ErrorCode.WRONG_PHASE, round::deal);
        round.placeBet("p1", 100);
        round.deal();
        assertCode(ErrorCode.WRONG_PHASE, () -> round.placeBet("p2", 100));
    }

    @Test
    public void dealerAndSettleRequireTheirPhases() {
        Round round = soloDealt(Rank.TEN, Rank.TEN, Rank.SEVEN, Rank.SEVEN);
        assertCode(ErrorCode.WRONG_PHASE, round::playDealer);
        assertCode(ErrorCode.WRONG_PHASE, round::settle);
    }

    @Test
    public void holeCardHiddenUntilDealerTurn() {
        Round round = new Round(shoe(Rank.TEN, Rank.TEN, Rank.SEVEN, Rank.SEVEN), List.of("p1"));
        assertTrue(round.isHoleCardHidden());
        round.placeBet("p1", 100);
        round.deal();
        assertTrue(round.isHoleCardHidden());
        round.apply("p1", Action.STAND);
        assertFalse(round.isHoleCardHidden());
        round.playDealer();
        assertFalse(round.isHoleCardHidden());
    }
}
