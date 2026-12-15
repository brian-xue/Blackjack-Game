package com.blackjack.server.db;

import com.blackjack.engine.card.Card;
import com.blackjack.engine.game.HandResult;
import com.blackjack.engine.rules.Outcome;
import java.sql.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** JDBC access to the hand_history table. Every method uses the caller's connection (and transaction). */
public class HandHistoryDao {

    /** Writes one settled hand. Cards are stored as comma-separated labels, e.g. "AS,KH". */
    public void insert(Connection c, long accountId, String roomCode, String roundId, HandResult r)
            throws SQLException {
        String sql = "INSERT INTO hand_history "
                + "(account_id, room_code, round_id, hand_index, cards, bet, outcome, net_change) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            ps.setString(2, roomCode);
            ps.setString(3, roundId);
            ps.setInt(4, r.handIndex());
            ps.setString(5, joinCards(r.cards())); // null cards → NOT NULL violation → rollback
            ps.setLong(6, r.bet());
            ps.setString(7, r.outcome() == null ? null : r.outcome().name());
            ps.setLong(8, r.netChange());
            ps.executeUpdate();
        }
    }

    // Returns the account's most recent hands, newest first (optional: a "history" screen).
    public List<HandResult> recentForAccount(Connection c, long accountId, int limit) throws SQLException {
        String sql = "SELECT a.username, h.hand_index, h.cards, h.bet, h.outcome, h.net_change "
                + "FROM hand_history h JOIN accounts a ON a.id = h.account_id "
                + "WHERE h.account_id = ? ORDER BY h.id DESC LIMIT ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            ps.setInt(2, limit);
            List<HandResult> list = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long bet = rs.getLong("bet");
                    long net = rs.getLong("net_change");
                    list.add(new HandResult(
                            rs.getString("username"),
                            rs.getInt("hand_index"),
                            splitCards(rs.getString("cards")),
                            bet,
                            Outcome.valueOf(rs.getString("outcome")),
                            bet + net,   // payback = bet + net change
                            net));
                }
            }
            return list;
        }
    }

    private static String joinCards(List<Card> cards) {
        if (cards == null) {
            return null;
        }
        return cards.stream().map(Card::label).collect(Collectors.joining(","));
    }

    private static List<Card> splitCards(String labels) {
        if (labels == null || labels.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(labels.split(",")).map(Card::fromLabel).toList();
    }
}
