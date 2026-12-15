package com.blackjack.protocol;

import com.blackjack.engine.game.RoundPhase;
import java.util.List;


public record TableSnapshot(String roomCode, boolean solo, String roomState, RoundPhase phase,
                            List<String> dealerCards,   // a null entry is the hidden hole card
                            Integer dealerValue,        // null while the hole card is hidden
                            List<SeatView> seats, String currentTurnPlayer,
                            long turnDeadlineMillis, long betDeadlineMillis,   // 0 = no timer
                            long minBet, long maxBet) {}