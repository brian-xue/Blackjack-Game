package com.blackjack.server.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.stream.Collectors;

import org.h2.jdbcx.JdbcConnectionPool;
import org.h2.tools.RunScript;

/** H2 connection management and schema initialization. */
public class Database {
    private final JdbcConnectionPool pool;


    public Database(String jdbcUrl)  {
        Objects.requireNonNull(jdbcUrl, "jdbcUrl must not be null");
        this.pool = JdbcConnectionPool.create(jdbcUrl, "sa", "");
    }  
    public void init()   {
        try(InputStream in = Database.class.getResourceAsStream("/schema.sql")) {
            if (in == null) {
                throw new IllegalStateException("schema.sql not found in resources");
            }
            try (Connection conn = getConnection();
                InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                RunScript.execute(conn, reader);
            }
        } catch (IOException | SQLException e) {
            throw new RuntimeException("Failed to initialize database schema", e);
        }

    }                           // runs schema.sql
    public Connection getConnection() throws SQLException {
        return pool.getConnection();
    }
    public <T> T inTransaction(SqlWork<T> work) {
        try (Connection c = getConnection()) {
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e instanceof RuntimeException re ? re : new RuntimeException(e);
            } finally {
                c.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }
    public void close() {
        pool.dispose();
    }
    @FunctionalInterface public interface SqlWork<T> { 
        T run(Connection c) throws SQLException; 
        }
}
