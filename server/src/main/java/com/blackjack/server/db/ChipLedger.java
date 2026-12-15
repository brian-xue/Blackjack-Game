package com.blackjack.server.db;

import com.blackjack.engine.game.HandResult;
import com.blackjack.protocol.ErrorCode;
import com.blackjack.server.RequestException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Transactional chip operations: bet, double, split, settle. */
public class ChipLedger {
    private final Database db;
    private final AccountDao accounts;
    private final HandHistoryDao history;

    public ChipLedger(Database db, AccountDao accounts, HandHistoryDao history) {
        this.db = Objects.requireNonNull(db, "db");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.history = Objects.requireNonNull(history, "history");
    }

    //Takes chips for a bet, double or split, in one transaction.  Returns the new balance.
    public long debit(long accountId, long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive, got " + amount);
        }
        return db.inTransaction(c -> {
            long balance = accounts.lockBalance(c, accountId);
            if (balance < amount) {
                throw new RequestException(ErrorCode.INSUFFICIENT_CHIPS,
                        "You have " + balance + " chips, need " + amount + ".");
            }
            accounts.updateBalance(c, accountId, balance - amount);
            return balance - amount;
        });
    }

    public long credit(long accountId, long amount){
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive, got " + amount);
        }
        return db.inTransaction(c -> {
            long balance = accounts.lockBalance(c, accountId);
            accounts.updateBalance(c, accountId, balance + amount);
            return balance + amount;
        });
    }

    public long placeBet(long accountId, long amount) { return debit(accountId, amount); }
    public long doubleDown(long accountId, long amount) { return debit(accountId, amount); }
    public long split(long accountId, long amount) { return debit(accountId, amount); }

    // Settles a round: updates all balances and writes all hand histories in one transaction.
    // Returns a map of accountId → new balance.
    public Map<Long, Long> settle(String roomCode, String roundId, List<SettledHand> hands) {
        if (hands == null || hands.isEmpty()) {
            throw new IllegalArgumentException("hands must not be null or empty");
        }
        return db.inTransaction(c -> {
            Map<Long, List<SettledHand>> byAccount =
                    hands.stream().collect(Collectors.groupingBy(SettledHand::accountId));
            List<Long> ids = new ArrayList<>(byAccount.keySet());
            Collections.sort(ids); // avoid deadlocks by locking in a consistent order

            Map<Long, Long> newBalances = new HashMap<>();
            for (long id : ids) {
                long balance = accounts.lockBalance(c, id);
                long payback = byAccount.get(id).stream().mapToLong(h -> h.result().payback()).sum();
                accounts.updateBalance(c, id, balance + payback);
                newBalances.put(id, balance + payback);
            }
            for (SettledHand h : hands) {
                history.insert(c, h.accountId(), roomCode, roundId, h.result());
            }
            return newBalances;
        });
    }

    // Returns the current balance of an account. Throws if the account does not exist.
    public long balance(long accountId) {
        return db.inTransaction(c -> accounts.findById(c, accountId)
                .map(Account::chips)
                .orElseThrow(() -> new IllegalArgumentException("No account with id " + accountId)));
    }

    public record SettledHand(long accountId, HandResult result) {}
}
