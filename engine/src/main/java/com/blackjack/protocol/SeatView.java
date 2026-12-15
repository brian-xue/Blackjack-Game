package com.blackjack.protocol;

import com.blackjack.engine.rules.Action;
import java.util.List;
import java.util.Set;

/** Read-only view of one seat inside a TableSnapshot. */
public record SeatView(String username, long chips, boolean host, boolean connected,
                       boolean sittingOut, List<HandView> hands, int activeHandIndex,
                       boolean currentTurn, Set<Action> legalActions) {} // legalActions empty for other viewers
