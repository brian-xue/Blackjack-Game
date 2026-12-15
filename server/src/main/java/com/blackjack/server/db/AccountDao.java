package com.blackjack.server.db;

import java.sql.*;
import java.util.Optional;
/** JDBC access to the accounts table. */
public class AccountDao {
    private static final String COLUMNS = "id, username, password_hash, chips, created_at";

    // inserts a new account and returns it
    public Account insert(Connection c, String username,
                          String hash, long chips) throws SQLException {
        String sql = "INSERT INTO accounts (username, password_hash, chips) VALUES (?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)){
            ps.setString(1, username);
            ps.setString(2, hash);
            ps.setLong(3, chips);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("Insert returned no generated keys");
                }
                long id = keys.getLong(1);
                return findById(c, id).orElseThrow(() -> new SQLException("Inserted account"+ id+ " not found"));
            }
        }
    }

    public Optional<Account> findByUsername(Connection c, String username) throws SQLException {
        String sql = "SELECT " + COLUMNS + " FROM accounts WHERE username = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)){
            ps.setString(1, username);
            return readOne(ps);
        }
    }


    public Optional<Account> findById(Connection c, long id) throws SQLException {
        String sql = "SELECT " + COLUMNS + " FROM accounts WHERE id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)){
            ps.setLong(1, id);
            return readOne(ps);
        }
    }

    // read the balance and lock the row until ther transaction ends.
    // two transaction on the same account run serially.
    public long lockBalance(Connection c, long id) throws SQLException {
        String sql = "SELECT chips FROM accounts WHERE id = ? FOR UPDATE";
        try (PreparedStatement ps = c.prepareStatement(sql)){
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Account not found: " + id);
                }
                return rs.getLong(1);
            }
        }
    }

    public void updateBalance(Connection c, long id, long newChips) throws SQLException {
        String sql = "UPDATE accounts SET chips = ? WHERE id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)){
            ps.setLong(1, newChips);
            ps.setLong(2, id);
            if (ps.executeUpdate() != 1) {
                throw new SQLException("Account not found: " + id);
            }
        }

    }

    //helper methods
    private Optional<Account> readOne(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            return rs.next() ? Optional.of(map(rs)) : Optional.empty();
        }
    }

    private Account map(ResultSet rs) throws SQLException {
        return new Account(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("password_hash"),
                rs.getLong("chips"),
                rs.getTimestamp("created_at").toInstant()
        );
    }
} 
