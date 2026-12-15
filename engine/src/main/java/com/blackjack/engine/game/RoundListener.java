package com.blackjack.engine.game;

import java.util.List;

/** Callback for events emitted by a Round. See implementation.md. */
public interface RoundListener {
    void onPhaseChanged(RoundPhase phase);
    void onTurnChanged(String playerId);
    void onSettled(List<HandResult> results);
}
