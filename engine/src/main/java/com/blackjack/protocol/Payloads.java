package com.blackjack.protocol;

import com.blackjack.engine.rules.Action;
import com.blackjack.engine.rules.Outcome;
import java.util.List;
import java.util.Set;

/** Small payload records, one per message type (section 5.2) */
public final class Payloads {
    private Payloads() {}
    public record Empty() {}
    public record Credentials(String username, String password) {}
    public record JoinRoom(String code) {}
    public record Kick(String username) {}
    public record Bet(long amount) {}
    public record ActionRequest(Action action) {}
    public record LoginOk(String username, long chips) {}
    public record Error(ErrorCode code, String message) {}
    public record RoomJoined(String code, boolean solo, String host) {}
    public record RoomUpdate(String code, String host, List<String> players, String state) {}
    public record YourTurn(long deadlineMillis, Set<Action> legalActions) {}
    public record RoundResult(List<ResultLine> lines) {}
    public record ResultLine(String username, int handIndex, long bet, Outcome outcome, long netChange) {}
    public record Balance(long chips) {}
}
