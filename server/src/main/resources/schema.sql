-- H2 schema: accounts, hand_history.
CREATE TABLE IF NOT EXISTS accounts (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    username      VARCHAR(16)  NOT NULL UNIQUE,
    password_hash VARCHAR(200) NOT NULL,
    chips         BIGINT       NOT NULL CHECK (chips >= 0),
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS hand_history (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    account_id  BIGINT      NOT NULL REFERENCES accounts(id),
    room_code   VARCHAR(8)  NOT NULL,
    round_id    VARCHAR(32) NOT NULL,
    hand_index  INT         NOT NULL,
    cards       VARCHAR(64) NOT NULL,      -- e.g. "AS,KH"
    bet         BIGINT      NOT NULL,
    outcome     VARCHAR(16) NOT NULL,
    net_change  BIGINT      NOT NULL,
    played_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_history_account ON hand_history(account_id);