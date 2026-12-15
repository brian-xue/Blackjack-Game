# Blackjack

A multiplayer blackjack game written in Java. It has three parts:

- **server**: runs the games and keeps the accounts.
- **client**: a Swing desktop window.
- **engine**: the game rules, used by both.

## Supported rules

**Table**
- 6-deck shoe, reshuffled once 75% of it has been dealt.
- Solo tables (1 player) or multiplayer rooms (up to 4 players, joined with a 6-character room code).
- New accounts start with **1000 chips**.
- Bets must be **even**, between **10 and 500** chips.

**Card values**
- 2–10 are worth their number. J, Q and K are worth 10.
- An ace is worth 11, or 1 if 11 would bust the hand. A hand counting an ace as 11 is "soft".

**Dealer**
- Gets two cards, one face down until the players have finished.
- Hits on 16 or less and **stands on all 17s**, including soft 17.
- A dealer blackjack ends the round straight away: every hand loses except a player blackjack, which pushes.
- The dealer doesn't draw if every player hand has already bust, surrendered or got a blackjack.

**Player actions**

| Action | When it's allowed |
|---|---|
| Hit | Any time on your hand. The hand stands automatically at 21. |
| Stand | Any time on your hand. |
| Double down | On any two-card hand, including after a split. Doubles your bet, deals you exactly one more card, then stands. |
| Split | As your first action, on two cards of the **same rank**. Once per round (no re-splitting). Each hand gets the original bet. |
| Surrender | As your first action, on your first two cards, and not after a split. Gives up the hand and returns half your bet. |

**Payouts**

| Result | Pays |
|---|---|
| Blackjack (ace + 10-value card on the first two cards) | 3:2 (bet 20, win 30) |
| Win | 1:1 |
| Push (tie) | Bet returned |
| Surrender | Half the bet returned |
| Lose or bust | Bet lost |

A 21 made from a split hand, or from three or more cards, counts as a normal 21, not a blackjack.

**Multiplayer timers**
- **Betting:** players have 20 seconds to bet. The round is dealt for everyone who has bet, and anyone who hasn't sits that round out.
- **Turns:** each player has 30 seconds per turn. When time runs out, the hand stands automatically.
- Solo tables have no timers.

## Setting up

You need:
- **JDK 17 or newer** (check with `java -version`).
- **Maven** is optional: the project includes the Maven wrapper (`./mvnw`), which downloads the right version the first time you use it.

The first build needs an internet connection to download Maven and the libraries (Gson, H2, JUnit).

## Building

From the `blackjack` folder:

```bash
./mvnw package -DskipTests
```

This builds two runnable jars:
- `server/target/server.jar`
- `client/target/client.jar`

To build and also run all the tests:

```bash
./mvnw package
```

On Windows, use `mvnw.cmd` instead of `./mvnw`.

## Running

**1. Start the server** (leave this terminal open):

```bash
java -jar server/target/server.jar
```

Optional arguments: `java -jar server/target/server.jar [port] [database path]`. The defaults are port `5050` and `./data/blackjack`. Accounts and chips are saved in that database, so they're kept when the server restarts. Press **Ctrl+C** to stop the server.

> **Stop the server before rebuilding.** `./mvnw package` overwrites `server.jar`, and a server still running from the old file can fail partway through a round (for example "Could not pay out this round"). Stop it, rebuild, then start it again.

**2. Start a client** in another terminal:

```bash
java -jar client/target/client.jar
```

To connect to a server on another computer or port: `java -jar client/target/client.jar [host] [port]`. The defaults are `localhost` and `5050`.

For multiplayer, start one client per player and log in with different accounts. One player clicks **Create Room** and shares the room code, and the others enter it and click **Join Room**.

**Text-mode client (optional)**

The same game can be played in the terminal:

```bash
java -cp client/target/client.jar com.blackjack.client.console.ConsoleClient [host] [port]
```

Type `help` once it starts to see the commands.
