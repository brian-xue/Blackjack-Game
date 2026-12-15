package com.blackjack.client.ui;

// protocol
import com.blackjack.engine.game.RoundPhase;
import com.blackjack.protocol.HandView;
import com.blackjack.protocol.Payloads;
import com.blackjack.protocol.SeatView;
import com.blackjack.protocol.TableSnapshot;

// client
import com.blackjack.client.controller.GameController;

// java and swing
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.TitledBorder;
import javax.swing.Timer;   // javax.swing.Timer runs on the EDT; not java.util.Timer

/**
 * Main game table
 *
 * North:  dealer HandPanel + room code (hidden in solo)
 * Center: one seat panel per player (GridLayout(1, seats))
 * South:  status label, result label, then a CardLayout holding BetPanel / ActionBar, + Leave
 */
public class TablePanel extends JPanel {

    // names of the controls CardLayout's cards
    private static final String BET = "bet";
    private static final String ACTIONS = "actions";

    static final Color FELT = new Color(20, 100, 60);       // table green
    private static final Color TEXT = Color.WHITE;          // labels on the felt

    private final GameController controller;

    private final JPanel dealerArea = new JPanel(new FlowLayout());
    private final JLabel roomLabel = new JLabel();
    private final JPanel seatsArea = new JPanel(new GridLayout(1, 1));

    private final JLabel statusLabel = new JLabel(" ");
    private final JLabel resultLabel = new JLabel(" ");
    private final CardLayout controlsLayout = new CardLayout();
    private final JPanel controls = new JPanel(controlsLayout);
    private final BetPanel betPanel;
    private final ActionBar actionBar;
    private final JButton leaveButton = new JButton("Leave");

    /** Fires every 500 ms to redraw the countdown. Display only: the server enforces time. */
    private final Timer countdown;
    private long deadlineMillis;      // 0 = no timer (always in solo)
    private String statusPrefix = ""; // e.g. "Your turn" — the countdown adds " — 23 s"

    // ---- last-round view ----
    // The server sends the finished table (dealer's cards, everyone's final hands) right before
    // ROUND_RESULT, and the next betting table clears it straight away. We keep that finished
    // table and show it, with each hand's outcome, until you place your next bet.
    private TableSnapshot lastPlayed;             // newest snapshot with cards on the table
    private TableSnapshot finishedTable;          // the round the last ROUND_RESULT belongs to
    private Payloads.RoundResult finishedResult;

    public TablePanel(GameController controller) {
        super(new BorderLayout());
        this.controller = controller;
        this.betPanel = new BetPanel(controller);
        this.actionBar = new ActionBar(controller);
        this.countdown = new Timer(500, e -> updateCountdown());

        setBackground(FELT);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel northPanel = new JPanel(new BorderLayout());
        northPanel.setOpaque(false);
        dealerArea.setOpaque(false);
        dealerArea.setBorder(feltBorder("Dealer"));
        roomLabel.setFont(roomLabel.getFont().deriveFont(Font.BOLD, 14f));
        roomLabel.setForeground(TEXT);
        roomLabel.setBorder(BorderFactory.createEmptyBorder(0,8,0,8));
        northPanel.add(dealerArea, BorderLayout.CENTER);
        northPanel.add(roomLabel, BorderLayout.EAST);
        add(northPanel, BorderLayout.NORTH);
        
        seatsArea.setOpaque(false);
        add(seatsArea, BorderLayout.CENTER);
        controls.setOpaque(false);
        betPanel.setOpaque(false);
        actionBar.setOpaque(false);
        controls.add(betPanel, BET);
        controls.add(actionBar, ACTIONS);

        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD, 14f));
        statusLabel.setForeground(TEXT);
        statusLabel.setHorizontalAlignment(JLabel.CENTER);
        resultLabel.setFont(resultLabel.getFont().deriveFont(Font.BOLD, 14f));
        resultLabel.setForeground(Color.YELLOW);
        resultLabel.setHorizontalAlignment(JLabel.CENTER);

        JPanel labelsRow = new JPanel(new GridLayout(2,1,2,2));
        labelsRow.setOpaque(false);
        labelsRow.add(statusLabel);
        labelsRow.add(resultLabel);

        // bottom row: bet panel / action bar in the middle, Leave on the right
        JPanel leaveRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        leaveRow.setOpaque(false);
        leaveRow.add(leaveButton);
        JPanel controlsRow = new JPanel(new BorderLayout(8, 0));
        controlsRow.setOpaque(false);
        controlsRow.add(controls, BorderLayout.CENTER);
        controlsRow.add(leaveRow, BorderLayout.EAST);

        JPanel southPanel = new JPanel(new BorderLayout(4, 6));
        southPanel.setOpaque(false);
        southPanel.add(labelsRow, BorderLayout.NORTH);
        southPanel.add(controlsRow, BorderLayout.SOUTH);
        add(southPanel, BorderLayout.SOUTH);
        
        leaveButton.addActionListener(e -> controller.leaveRoom());
    }

    /** Redraws the whole table from a snapshot (called by MainFrame.render). */
    public void render(TableSnapshot s) {
        roomLabel.setVisible(!s.solo());
        if(!s.solo()) {
            roomLabel.setText("Room " + s.roomCode());
        }

        if (finishedTable != null && !Objects.equals(finishedTable.roomCode(), s.roomCode())) {
            clearLastRound();   // a different table: the old round doesn't belong here
        }
        if (s.phase() != RoundPhase.BETTING && !s.dealerCards().isEmpty()) {
            lastPlayed = s;
            if (s.phase() == RoundPhase.PLAYER_TURNS) {
                clearLastRound();   // a new round has been dealt
            }
        }

        SeatView me = mySeat(s);

        // While betting, until you've bet, show how the last round ended instead of an empty table.
        boolean showLastRound = s.phase() == RoundPhase.BETTING
                && finishedTable != null && finishedResult != null
                && (me == null || me.hands().isEmpty());
        TableSnapshot table = showLastRound ? finishedTable : s;

        dealerArea.removeAll();
        dealerArea.setBorder(feltBorder(showLastRound ? "Dealer — last round" : "Dealer"));
        if (table.dealerCards().isEmpty()) {
            // keep a card's height so the table doesn't jump while betting
            dealerArea.add(Box.createRigidArea(new Dimension(0, 108)));
        } else {
            dealerArea.add(new HandPanel(table.dealerCards(), table.dealerValue()));
        }

        List<SeatView> seats = showLastRound ? lastRoundSeats(s) : s.seats();
        seatsArea.removeAll();
        seatsArea.setLayout(new GridLayout(1, Math.max(1, seats.size()), 8, 0));
        for(SeatView seat : seats) {
            seatsArea.add(buildSeatPanel(seat, s, showLastRound ? netByPlayer().get(seat.username()) : null));
        }

        boolean canBet = canBet(s, me);
        controlsLayout.show(controls, canBet ? BET : ACTIONS);
        betPanel.setEnabled(canBet);   // back on for a new round, or after a rejected bet

        actionBar.setEnabledActions(me == null ? Set.of() : me.legalActions());
        
        if(me != null){
            betPanel.setBalance(me.chips());
        }
        
        // The last result stays up through the next betting screen, and goes once you've
        // bet (you have a hand again) or the cards are dealt.
        boolean betPlaced = s.phase() == RoundPhase.BETTING && me != null && !me.hands().isEmpty();
        if (betPlaced || s.phase() == RoundPhase.PLAYER_TURNS) {
            resultLabel.setText(" ");
        }

        updateStatus(s, me);
        revalidate(); 
        repaint();
    }

    /** Shows your hands' outcomes, e.g. "+30 Blackjack!", until the next bet. */
    public void showRoundResult(Payloads.RoundResult result) {
        if (result == null || result.lines() == null) {
            return;
        }
        finishedTable = lastPlayed;   // the dealer-turn table that came just before this result
        finishedResult = result;
        String me = controller.username();
        List<String> parts = new ArrayList<>();
        for (var line : result.lines()){
            if (Objects.equals(line.username(), me)) {
                long net = line.netChange();
                String prefix = net >= 0 ? "+" + net : String.valueOf(net);
                parts.add(prefix + " " + outcomeText(line.outcome()));
            }
        }
        if (!parts.isEmpty()) {   // nothing to show if you sat this round out
            resultLabel.setText(String.join("   |   ", parts));
        }
    }

    public void setBalance(long chips) {
        betPanel.setBalance(chips);
    }

    /** Stops the countdown timer; MainFrame calls this when leaving the table. */
    public void stopCountdown() {
        countdown.stop();
        deadlineMillis = 0L;
        clearLastRound();   // leaving the table
        lastPlayed = null;
    }

    //  helpers

    /** Username, chips, tags (host / disconnected / sitting out), and one HandPanel per hand. */
    private JPanel buildSeatPanel(SeatView seat, TableSnapshot s, Long lastRoundNet) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setOpaque(false);
        String title = seat.username() + (seat.username().equals(controller.username()) ? " (you)" : "");
        panel.setBorder(feltBorder(seat.currentTurn() ? "▶ " + title : title));
        
        List<String> tags = new ArrayList<>();
        if (seat.host() && !s.solo()) {
            tags.add("host");
        }
        if (!seat.connected()) {
            tags.add("disconnected");
        }
        if (seat.sittingOut()) {
            tags.add("sitting out");
        }
        String infoText = seat.chips() + " chips" + (tags.isEmpty() ? "" : " (" + String.join(", ", tags) + ")");
        if (lastRoundNet != null) {
            infoText += "   ·   last round " + (lastRoundNet >= 0 ? "+" + lastRoundNet : lastRoundNet);
        }
        JLabel infoLabel = new JLabel(infoText);
        infoLabel.setForeground(TEXT);
        infoLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(infoLabel);

        List<HandView> hands = seat.hands();
        for (int i = 0; i < hands.size(); i++) {
            boolean active = seat.currentTurn() && i == seat.activeHandIndex();
            HandPanel hp = new HandPanel(hands.get(i), active);
            hp.setAlignmentX(Component.LEFT_ALIGNMENT);
            // BoxLayout would stretch the hand to fill the column; keep it its own height
            hp.setMaximumSize(new Dimension(Integer.MAX_VALUE, hp.getPreferredSize().height));
            panel.add(hp);
        }
        panel.add(Box.createVerticalGlue());   // spare space goes below the hands
        return panel;
    }

    /**
     * The finished round's seats, with each hand's outcome filled in from ROUND_RESULT and the
     * chips taken from the current table (so balances are up to date). Players who sat the
     * round out aren't in the finished table, so they aren't shown.
     */
    private List<SeatView> lastRoundSeats(TableSnapshot now) {
        Map<String, Long> chipsNow = new HashMap<>();
        for (SeatView seat : now.seats()) {
            chipsNow.put(seat.username(), seat.chips());
        }
        List<SeatView> seats = new ArrayList<>();
        for (SeatView seat : finishedTable.seats()) {
            if (seat.hands().isEmpty()) {
                continue;   // sat this round out
            }
            List<HandView> hands = new ArrayList<>();
            for (int i = 0; i < seat.hands().size(); i++) {
                HandView h = seat.hands().get(i);
                Payloads.ResultLine line = resultLine(seat.username(), i);
                hands.add(new HandView(h.cards(), h.value(), h.soft(),
                        line != null ? line.bet() : h.bet(), h.status(),
                        line != null ? line.outcome() : h.outcome()));
            }
            seats.add(new SeatView(seat.username(), chipsNow.getOrDefault(seat.username(), seat.chips()),
                    seat.host(), seat.connected(), false, hands, -1, false, Set.of()));
        }
        return seats;
    }

    private Payloads.ResultLine resultLine(String username, int handIndex) {
        for (Payloads.ResultLine line : finishedResult.lines()) {
            if (Objects.equals(line.username(), username) && line.handIndex() == handIndex) {
                return line;
            }
        }
        return null;
    }

    /** Each player's total chips won or lost last round (split hands added together). */
    private Map<String, Long> netByPlayer() {
        Map<String, Long> net = new HashMap<>();
        for (Payloads.ResultLine line : finishedResult.lines()) {
            net.merge(line.username(), line.netChange(), Long::sum);
        }
        return net;
    }

    private void clearLastRound() {
        finishedTable = null;
        finishedResult = null;
    }

    /** own seat in the snapshot, or null. */
    private SeatView mySeat(TableSnapshot s) {
        String me = controller.username();
        if (me == null) {
            return null;
        }
        for (SeatView seat : s.seats()) {
            if (me.equals(seat.username())) {
                return seat;
            }
        }
        return null;
    }

    /** True when the bet panel should be shown: betting, you're playing, and no bet yet. */
    private boolean canBet(TableSnapshot s, SeatView me) {
        return s.phase() == RoundPhase.BETTING
                && me != null
                && !me.sittingOut()
                && me.hands().isEmpty();
    }

    /** Sets statusPrefix and deadlineMillis, then starts or stops the countdown. */
    private void updateStatus(TableSnapshot s, SeatView me) {
        RoundPhase phase = s.phase();
        if (phase == RoundPhase.BETTING) {
            if (me == null || me.sittingOut()) {
                statusPrefix = "Sitting out this round";
            } else if (me.hands().isEmpty()) {
                statusPrefix = "Place your bet";
            } else {
                statusPrefix = "Waiting for other bets";
            }
            deadlineMillis = s.betDeadlineMillis();
        } else if (phase == RoundPhase.PLAYER_TURNS) {
            String current = s.currentTurnPlayer();
            if (Objects.equals(current, controller.username())) {
                statusPrefix = "Your turn";
            } else {
                statusPrefix = "Waiting for " + current;
            }
            deadlineMillis = s.turnDeadlineMillis();
        } else if (phase == RoundPhase.DEALER_TURN) {
            statusPrefix = "Dealer is playing…";
            deadlineMillis = 0L;
        } else {
            statusPrefix = "";
            deadlineMillis = 0L;
        }

        if (deadlineMillis > 0L) {
            if (!countdown.isRunning()) {
                countdown.start();
            }
        } else {
            countdown.stop();
        }
        updateCountdown();

    }

    /** A titled border whose title is readable on the green felt. */
    private static TitledBorder feltBorder(String title) {
        TitledBorder b = BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(new Color(255, 255, 255, 90)), title);
        b.setTitleColor(TEXT);
        return b;
    }

    private static String outcomeText(com.blackjack.engine.rules.Outcome o) {
        return switch (o) {
            case BLACKJACK -> "Blackjack!";
            case WIN -> "Win";
            case PUSH -> "Push";
            case LOSS -> "Lose";
            case BUST -> "Bust";
            case SURRENDER -> "Surrendered";
        };
    }

    /** Runs every 500 ms: statusPrefix + " — N s" while there is a deadline. */
    private void updateCountdown() {
        if (deadlineMillis > 0L) {
            long left = Math.max(0L, (deadlineMillis - System.currentTimeMillis()) / 1000L);
            statusLabel.setText(statusPrefix + " — " + left + " s");
        } else {
            statusLabel.setText(statusPrefix.isEmpty() ? " " : statusPrefix);
        }
    }
}
