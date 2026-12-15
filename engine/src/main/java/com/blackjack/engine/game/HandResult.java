package com.blackjack.engine.game;

import com.blackjack.engine.card.Card;
import com.blackjack.engine.rules.Outcome;
import java.util.List;

/** Result of one settled hand, passed from Round to the server's ChipLedger */
public record HandResult(String playerId, int handIndex, List<Card> cards,
                         long bet, Outcome outcome, long payback, long netChange) {}
