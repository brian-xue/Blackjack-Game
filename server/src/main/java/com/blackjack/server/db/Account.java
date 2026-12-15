package com.blackjack.server.db;

import java.time.Instant;

/** Account record: id, username, password hash, chips.*/
public record Account(long id, String username, String passwordHash, long chips, Instant createdAt) {}