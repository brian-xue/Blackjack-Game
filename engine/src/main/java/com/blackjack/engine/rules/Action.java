package com.blackjack.engine.rules;

/** Player actions: hit, stand, double, split, surrender. See implementation.md. */
public enum Action {
    HIT, // Draw another card

    STAND, // End turn, no more cards drawn

    DOUBLE_DOWN, // Double bet, draw one card, end turn

    SPLIT, // Split hand into two hands

    SURRENDER; // Give up half the bet and end turn
}
