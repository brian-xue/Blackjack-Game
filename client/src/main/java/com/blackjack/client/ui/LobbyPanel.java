package com.blackjack.client.ui;

import com.blackjack.client.controller.GameController;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Font;
import java.awt.Insets;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.util.Objects;

/** Choose solo, create a room, or join a room by code*/
public class LobbyPanel extends JPanel {

    private final GameController controller;
    private final JLabel welcomeLabel = new JLabel();
    private final JButton soloButton = new JButton("Solo");
    private final JButton createButton = new JButton("Create Room");
    private final JTextField codeField = new JTextField(8);
    private final JButton joinButton = new JButton("Join Room");

    private String username = "";

    public LobbyPanel(GameController controller) {
        super(new GridBagLayout());
        this.controller = Objects.requireNonNull(controller, "controller");

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // welcomeLabel
        welcomeLabel.setFont(welcomeLabel.getFont().deriveFont(Font.BOLD, 16f));
        welcomeLabel.setHorizontalAlignment(JLabel.CENTER);
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.gridwidth = 2;
        add(welcomeLabel, gbc);

        // soloButton
        gbc.gridy = 1;
        add(soloButton, gbc);

        // createRoomButton
        gbc.gridy = 2;
        add(createButton, gbc);

        // codeField + joinButton
        gbc.gridwidth = 1;
        gbc.gridy = 3;
        gbc.gridx = 0;
        add(codeField, gbc);
        gbc.gridx = 1;
        add(joinButton, gbc);

        // listeners
        soloButton.addActionListener(e -> {
            setBusy(true);
            controller.startSolo();
        });
        createButton.addActionListener(e -> {
            setBusy(true);
            controller.createRoom();
        });
        Runnable joinAction = () -> {
            String code = codeField.getText().trim();
            if (code.isEmpty()) {
                controller.joinRoom(code);   // sends nothing; shows "Enter a room code."
                return;
            }
            setBusy(true);
            controller.joinRoom(code);
        };

        joinButton.addActionListener(e -> joinAction.run());
        codeField.addActionListener(e -> joinAction.run());

    }

    /** Called by MainFrame.showLobby. */
    public void setUser(String username, long chips) {
        this.username = username != null ? username : "";
        setBalance(chips);
        codeField.setText("");
        setBusy(false);
    }

    public void setBalance(long chips) {
        welcomeLabel.setText("Logged in as " + username + " — " + chips + " chips");
    }

    /** Disables the buttons while a create/join request is waiting for its reply. */
    public void setBusy(boolean busy) {
        soloButton.setEnabled(!busy);
        createButton.setEnabled(!busy);
        codeField.setEnabled(!busy);
        joinButton.setEnabled(!busy);
    }
}
