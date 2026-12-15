package com.blackjack.protocol;

import com.blackjack.engine.hand.HandStatus;
import com.blackjack.engine.rules.Outcome;
import java.util.List;

/** Read-only view of one hand inside a SeatView. See implementation.md. */
public record HandView(List<String> cards, int value, 
                        boolean soft, long bet,
                       HandStatus status, Outcome outcome) {}            // outcome null until settled

