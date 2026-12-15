package com.blackjack.client.console;

import com.blackjack.client.controller.GameController;
import com.blackjack.client.controller.GameController.Screen;
import com.blackjack.client.net.ServerConnection;
import com.blackjack.engine.card.Card;
import com.blackjack.engine.game.RoundPhase;
import com.blackjack.engine.rules.Action;
import com.blackjack.protocol.HandView;
import com.blackjack.protocol.Payloads;
import com.blackjack.protocol.SeatView;
import com.blackjack.protocol.TableSnapshot;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * A text-mode client for trying the game without the Swing UI. It uses the real
 * ServerConnection and GameController, so it also tests the client code the GUI will use.
 *
 * <pre>
 * java -cp client/target/client.jar com.blackjack.client.console.ConsoleClient [host] [port]
 * </pre>
 *
 * Threads: the main thread reads commands; every controller call and every view callback runs
 * on one "console-ui" thread, which plays the part of the Swing EDT.
 */
public final class ConsoleClient implements GameController.GameView {

    private static final boolean COLOR = System.console() != null && System.getenv("NO_COLOR") == null;
    private static final String RED = COLOR ? "\u001B[31m" : "";
    private static final String BOLD = COLOR ? "\u001B[1m" : "";
    private static final String DIM = COLOR ? "\u001B[2m" : "";
    private static final String RESET = COLOR ? "\u001B[0m" : "";

    private final ExecutorService ui = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "console-ui");
        t.setDaemon(true);
        return t;
    });
    private final GameController controller;
    private TableSnapshot lastShown; // to skip printing the same table twice

    private ConsoleClient(String host, int port) {
        controller = new GameController(new ServerConnection(), this, host, port, ui, r -> {
            Thread t = new Thread(r, "connect");
            t.setDaemon(true);
            t.start();
        });
    }

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : GameController.DEFAULT_HOST;
        int port = args.length > 1 ? Integer.parseInt(args[1]) : GameController.DEFAULT_PORT;
        new ConsoleClient(host, port).run(host, port);
    }

    // ================================================================== input (main thread)

    private void run(String host, int port) throws Exception {
        say(BOLD + "Blackjack console client" + RESET + " — server " + host + ":" + port);
        say("Type " + BOLD + "help" + RESET + " for commands. Start with: register <name> <password>  or  login <name> <password>");
        prompt();
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = in.readLine()) != null) {
            if (!handle(line.trim(), in)) {
                break;
            }
        }
        // quit or end of input: leave the room and close the connection cleanly
        ui.submit(controller::shutdown).get(2, TimeUnit.SECONDS);
        ui.shutdown();
        say("Bye.");
    }

    /** Runs one command. Returns false to quit. */
    private boolean handle(String line, BufferedReader in) throws IOException {
        if (line.isEmpty()) {
            prompt();
            return true;
        }
        String[] w = line.split("\\s+");
        String cmd = w[0].toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "quit", "exit", "q" -> {
                return false;
            }
            case "help", "?" -> {
                ui.execute(this::printHelp);
                return true;
            }
            case "login", "register" -> {
                if (w.length < 2) {
                    say("Usage: " + cmd + " <name> [password]");
                    prompt();
                    return true;
                }
                char[] pw = w.length >= 3 ? w[2].toCharArray() : readPassword(in);
                String name = w[1];
                ui.execute(() -> {
                    if (cmd.equals("login")) {
                        controller.login(name, pw);
                    } else {
                        controller.register(name, pw);
                    }
                });
                return true; // the reply prints the next screen and prompt
            }
            case "solo" -> ui.execute(controller::startSolo);
            case "create" -> ui.execute(controller::createRoom);
            case "join" -> {
                String code = w.length > 1 ? w[1] : "";
                ui.execute(() -> controller.joinRoom(code));
            }
            case "start" -> ui.execute(controller::startGame);
            case "kick" -> {
                if (w.length < 2) {
                    say("Usage: kick <name>");
                    prompt();
                    return true;
                }
                ui.execute(() -> controller.kick(w[1]));
            }
            case "leave" -> ui.execute(controller::leaveRoom);
            case "bet", "b" -> {
                long amount;
                try {
                    amount = Long.parseLong(w.length > 1 ? w[1] : "");
                } catch (NumberFormatException e) {
                    say("Usage: bet <amount>   e.g. bet 20");
                    prompt();
                    return true;
                }
                ui.execute(() -> controller.placeBet(amount));
            }
            case "hit", "h" -> act(Action.HIT);
            case "stand", "s" -> act(Action.STAND);
            case "double", "d" -> act(Action.DOUBLE_DOWN);
            case "split", "p" -> act(Action.SPLIT);
            case "surrender", "r" -> act(Action.SURRENDER);
            case "table", "t" -> ui.execute(() -> {
                lastShown = null;
                TableSnapshot s = controller.lastSnapshot();
                if (s != null) {
                    render(s);
                } else {
                    say("No table to show.");
                    prompt();
                }
            });
            default -> {
                say("Unknown command \"" + cmd + "\". Type help.");
                prompt();
            }
        }
        return true;
    }

    private void act(Action a) {
        ui.execute(() -> controller.act(a));
    }

    private static char[] readPassword(BufferedReader in) throws IOException {
        Console c = System.console();
        if (c != null) {
            char[] pw = c.readPassword("password: ");
            return pw == null ? new char[0] : pw;
        }
        System.out.print("password: ");
        System.out.flush();
        String line = in.readLine();
        return line == null ? new char[0] : line.toCharArray();
    }

    // ================================================================== GameView (console-ui thread)

    @Override
    public void showLogin() {
        lastShown = null;
        say("");
        say(BOLD + "== Login ==" + RESET + "  register <name> <password>  |  login <name> <password>");
        prompt();
    }

    @Override
    public void showLobby(String username, long chips) {
        lastShown = null;
        say("");
        say(BOLD + "== Lobby ==" + RESET + "  logged in as " + username + " — " + chips + " chips");
        say("  solo            play alone against the dealer");
        say("  create          make a room and get a code for friends");
        say("  join <code>     join a friend's room");
        prompt();
    }

    @Override
    public void showWaitingRoom(Payloads.RoomUpdate room, boolean isHost) {
        lastShown = null;
        say("");
        say(BOLD + "== Waiting room " + room.code() + " ==" + RESET
                + "  (share this code; up to 4 players)");
        List<String> names = new ArrayList<>();
        for (String p : room.players()) {
            names.add(p.equals(room.host()) ? p + " (host)" : p);
        }
        say("  players: " + String.join(", ", names));
        say(isHost ? "  start | kick <name> | leave" : "  waiting for " + room.host() + " to start... (leave to go back)");
        prompt();
    }

    @Override
    public void showTable() {
        lastShown = null;
        say("");
        say(BOLD + "== Table ==" + RESET + "  hit (h) | stand (s) | double (d) | split (p) | surrender (r) | bet <n> | leave");
    }

    @Override
    public void render(TableSnapshot s) {
        if (s.equals(lastShown)) {
            return; // the server often sends the same table twice; print it once
        }
        lastShown = s;
        String me = controller.username();

        say("");
        String title = s.solo() ? "Solo table" : "Table " + s.roomCode();
        say(DIM + "──── " + title + " · " + phaseName(s.phase()) + " ────" + RESET);

        String dealerValue = s.dealerValue() == null ? (s.dealerCards().isEmpty() ? "" : "?") : String.valueOf(s.dealerValue());
        say(String.format("  %-14s %s %s", "Dealer", cards(s.dealerCards()), dealerValue.isEmpty() ? "" : "= " + dealerValue));

        SeatView mine = null;
        for (SeatView seat : s.seats()) {
            boolean isMe = seat.username().equals(me);
            if (isMe) {
                mine = seat;
            }
            List<String> tags = new ArrayList<>();
            tags.add(seat.chips() + " chips");
            if (seat.host() && !s.solo()) tags.add("host");
            if (!seat.connected()) tags.add("disconnected");
            if (seat.sittingOut()) tags.add("sitting out");
            String name = (seat.currentTurn() ? "▶ " : "  ") + seat.username() + (isMe ? " (you)" : "");
            say(String.format("%s%-16s%s %s", isMe ? BOLD : "", name, isMe ? RESET : "", DIM + String.join(" · ", tags) + RESET));

            List<HandView> hands = seat.hands();
            for (int i = 0; i < hands.size(); i++) {
                HandView h = hands.get(i);
                boolean active = seat.currentTurn() && i == seat.activeHandIndex();
                String label = hands.size() > 1 ? "hand " + (i + 1) : "";
                String value = (h.soft() ? "soft " : "") + h.value();
                String result = h.outcome() != null ? h.outcome().name()
                        : h.status() == null ? "" : h.status().name();
                say(String.format("   %s%-6s %s = %-8s bet %-4d %s", active ? "→" : " ", label,
                        cards(h.cards()), value, h.bet(), result.equals("ACTIVE") ? "" : result));
            }
        }

        say("  " + BOLD + statusLine(s, mine, me) + RESET);
        prompt();
    }

    @Override
    public void showRoundResult(Payloads.RoundResult result) {
        String me = controller.username();
        List<String> parts = new ArrayList<>();
        for (Payloads.ResultLine l : result.lines()) {
            String who = l.username().equals(me) ? "you" : l.username();
            String change = (l.netChange() >= 0 ? "+" : "") + l.netChange();
            parts.add(who + (handCount(result, l.username()) > 1 ? " hand " + (l.handIndex() + 1) : "")
                    + ": " + l.outcome() + " " + change);
        }
        say(BOLD + "  Result → " + String.join(" | ", parts) + RESET);
    }

    @Override
    public void updateBalance(long chips) {
        say(DIM + "  balance: " + chips + " chips" + RESET);
    }

    @Override
    public void showError(String text) {
        say(RED + "  ! " + text + RESET);
        prompt();
    }

    // ================================================================== formatting

    private String statusLine(TableSnapshot s, SeatView mine, String me) {
        RoundPhase phase = s.phase();
        if (phase == null) {
            return "Waiting...";
        }
        switch (phase) {
            case BETTING -> {
                if (mine == null || mine.sittingOut()) {
                    return "You sit this round out — wait for the next one.";
                }
                if (mine.hands().isEmpty()) {
                    return "Place your bet: bet <" + s.minBet() + "-" + s.maxBet() + ">   (you have "
                            + mine.chips() + " chips)" + secondsLeft(s.betDeadlineMillis());
                }
                return "Bet placed. Waiting for the other players..." + secondsLeft(s.betDeadlineMillis());
            }
            case PLAYER_TURNS -> {
                if (me != null && me.equals(s.currentTurnPlayer()) && mine != null) {
                    return "Your turn: " + actionList(mine.legalActions()) + secondsLeft(s.turnDeadlineMillis());
                }
                return "Waiting for " + s.currentTurnPlayer() + "..." + secondsLeft(s.turnDeadlineMillis());
            }
            default -> {
                return "Dealer's turn...";
            }
        }
    }

    private static String actionList(Set<Action> actions) {
        List<String> out = new ArrayList<>();
        for (Action a : Action.values()) { // keep a fixed order
            if (actions.contains(a)) {
                out.add(switch (a) {
                    case HIT -> "hit (h)";
                    case STAND -> "stand (s)";
                    case DOUBLE_DOWN -> "double (d)";
                    case SPLIT -> "split (p)";
                    case SURRENDER -> "surrender (r)";
                });
            }
        }
        return String.join(" | ", out);
    }

    private static String secondsLeft(long deadlineMillis) {
        if (deadlineMillis <= 0) {
            return "";
        }
        long s = Math.max(0, (deadlineMillis - System.currentTimeMillis() + 999) / 1000);
        return "   [" + s + "s left]";
    }

    private static String phaseName(RoundPhase p) {
        return p == null ? "waiting" : p.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String cards(List<String> labels) {
        List<String> out = new ArrayList<>();
        for (String label : labels) {
            out.add(card(label));
        }
        return String.join(" ", out) + padding(labels);
    }

    /** Keeps the value column lined up even though colour codes take no space on screen. */
    private static String padding(List<String> labels) {
        int visible = 0;
        for (String l : labels) {
            visible += (l == null ? 2 : symbolLabel(l).length()) + 1;
        }
        return " ".repeat(Math.max(1, 15 - visible));
    }

    private static String card(String label) {
        if (label == null) {
            return "??";
        }
        String text = symbolLabel(label);
        try {
            return Card.fromLabel(label).suit().isRed() ? RED + text + RESET : text;
        } catch (IllegalArgumentException e) {
            return label;
        }
    }

    private static String symbolLabel(String label) {
        if (label == null || label.length() < 2) {
            return String.valueOf(label);
        }
        String rank = label.substring(0, label.length() - 1);
        String suit = switch (label.charAt(label.length() - 1)) {
            case 'S' -> "♠";
            case 'H' -> "♥";
            case 'D' -> "♦";
            case 'C' -> "♣";
            default -> label.substring(label.length() - 1);
        };
        return rank + suit;
    }

    private static int handCount(Payloads.RoundResult r, String user) {
        int n = 0;
        for (Payloads.ResultLine l : r.lines()) {
            if (l.username().equals(user)) {
                n++;
            }
        }
        return n;
    }

    private void printHelp() {
        say("");
        say(BOLD + "Commands" + RESET);
        say("  register <name> <pw>   login <name> [pw]    quit");
        say("  solo | create | join <code> | start | kick <name> | leave");
        say("  bet <n>  (b)   hit (h)   stand (s)   double (d)   split (p)   surrender (r)");
        say("  table (t)      show the table again");
        Screen screen = controller.screen();
        say(DIM + "  (you are on the " + screen.name().toLowerCase(Locale.ROOT) + " screen)" + RESET);
        prompt();
    }

    private static synchronized void say(String text) {
        System.out.println(text);
    }

    private static synchronized void prompt() {
        System.out.print("> ");
        System.out.flush();
    }
}
