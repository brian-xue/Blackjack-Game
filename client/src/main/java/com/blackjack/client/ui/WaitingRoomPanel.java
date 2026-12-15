package com.blackjack.client.ui;

import com.blackjack.client.controller.GameController;
import com.blackjack.protocol.Payloads;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.Timer;

/** Multiplayer waiting room: code, players, Start / Kick / Leave */
public class WaitingRoomPanel extends JPanel {

    /** The server seats at most this many players (Room.MAX_SEATS). */
    private static final int MAX_PLAYERS = 4;
    private static final String HOST_SUFFIX = " (host)";
    private static final String YOU_SUFFIX = " (you)";

    private final GameController controller;
    private final JLabel codeLabel = new JLabel();
    private final JButton copyButton = new JButton("Copy");
    private final JLabel hintLabel = new JLabel(" ", SwingConstants.CENTER);
    private final JLabel countLabel = new JLabel();
    private final DefaultListModel<String> playerModel = new DefaultListModel<>();
    private final JList<String> playerList = new JList<>(playerModel);
    private final JButton startButton = new JButton("Start Game");
    private final JButton kickButton = new JButton("Kick");
    private final JButton leaveButton = new JButton("Leave");

    private String roomCode = "";
    private String hostName = "";
    private boolean isHost;

    public WaitingRoomPanel(GameController controller) {
        super(new BorderLayout(0, 12));
        this.controller = Objects.requireNonNull(controller, "controller");
        setBorder(BorderFactory.createEmptyBorder(30, 200, 30, 200));

        // north: the room code (big, so it's easy to read out to a friend), Copy, and a hint
        codeLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 32));
        JPanel codeRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 0));
        codeRow.add(codeLabel);
        codeRow.add(copyButton);
        JPanel north = new JPanel();
        north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
        codeRow.setAlignmentX(CENTER_ALIGNMENT);
        hintLabel.setAlignmentX(CENTER_ALIGNMENT);
        north.add(codeRow);
        north.add(hintLabel);
        add(north, BorderLayout.NORTH);

        // center: "Players (2/4)" above the list
        playerList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        playerList.setFont(playerList.getFont().deriveFont(16f));
        playerList.setFixedCellHeight(28);
        JScrollPane scroll = new JScrollPane(playerList);
        scroll.setPreferredSize(new Dimension(300, 160));
        JPanel center = new JPanel(new BorderLayout(0, 6));
        center.add(countLabel, BorderLayout.NORTH);
        center.add(scroll, BorderLayout.CENTER);
        add(center, BorderLayout.CENTER);

        // south: Start / Kick / Leave
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 0));
        buttons.add(startButton);
        buttons.add(kickButton);
        buttons.add(leaveButton);
        add(buttons, BorderLayout.SOUTH);

        copyButton.addActionListener(e -> copyCode());
        startButton.addActionListener(e -> {
            startButton.setEnabled(false);   // no double start; the next update (or an error) re-enables
            controller.startGame();
        });
        kickButton.addActionListener(e -> kickSelected());
        leaveButton.addActionListener(e -> controller.leaveRoom());
        playerList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateButtons();
            }
        });

        updateButtons();
    }

    /** Refreshes everything from the latest ROOM_UPDATE (called by MainFrame.showWaitingRoom). */
    public void update(Payloads.RoomUpdate room, boolean isHost) {
        String selected = selectedName();   // keep the same player selected across updates
        boolean newRoom = !Objects.equals(roomCode, room.code());

        this.roomCode = room.code() != null ? room.code() : "";
        this.hostName = room.host() != null ? room.host() : "";
        this.isHost = isHost;

        codeLabel.setText("Room " + roomCode);
        hintLabel.setText(isHost
                ? "Share this code with friends, then press Start Game."
                : "Waiting for " + hostName + " to start the game...");

        List<String> players = room.players() != null ? room.players() : List.of();
        playerModel.clear();
        for (String name : players) {
            String shown = name;
            if (name.equals(hostName)) {
                shown += HOST_SUFFIX;
            }
            if (name.equals(controller.username())) {
                shown += YOU_SUFFIX;
            }
            playerModel.addElement(shown);
        }
        countLabel.setText("Players (" + players.size() + "/" + MAX_PLAYERS + ")");

        if (!newRoom && selected != null) {
            for (int i = 0; i < players.size(); i++) {
                if (players.get(i).equals(selected)) {
                    playerList.setSelectedIndex(i);
                }
            }
        }
        if (newRoom) {
            copyButton.setText("Copy");
        }
        startButton.setEnabled(true);   // a new update means the last request is finished
        updateButtons();
    }

    private void updateButtons() {
        startButton.setVisible(isHost);
        kickButton.setVisible(isHost);
        String selected = selectedName();
        // only other players can be kicked; the host can't kick themselves
        kickButton.setEnabled(isHost && selected != null && !selected.equals(hostName));
    }

    /** The selected username, without the " (host)" / " (you)" tags; null if nothing is selected. */
    private String selectedName() {
        String shown = playerList.getSelectedValue();
        if (shown == null) {
            return null;
        }
        if (shown.endsWith(YOU_SUFFIX)) {
            shown = shown.substring(0, shown.length() - YOU_SUFFIX.length());
        }
        if (shown.endsWith(HOST_SUFFIX)) {
            shown = shown.substring(0, shown.length() - HOST_SUFFIX.length());
        }
        return shown;
    }

    private void kickSelected() {
        String name = selectedName();
        if (name == null) {
            return;
        }
        int answer = JOptionPane.showConfirmDialog(this,
                "Remove " + name + " from the room?", "Kick player",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer == JOptionPane.OK_OPTION) {
            controller.kick(name);
        }
    }

    private void copyCode() {
        if (roomCode.isEmpty()) {
            return;
        }
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(roomCode), null);
            copyButton.setText("Copied!");
            Timer reset = new Timer(1500, e -> copyButton.setText("Copy"));
            reset.setRepeats(false);
            reset.start();
        } catch (IllegalStateException e) {
            // another program is holding the clipboard; the code is still on screen
            copyButton.setText("Copy");
        }
    }
}
