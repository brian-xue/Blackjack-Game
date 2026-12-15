package com.blackjack.client.ui;

import com.blackjack.client.controller.GameController;
import java.awt.Color;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Arrays;
import java.util.Objects;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;

/**
 * Login / register screen. The controller connects to the server on the first
 * click, off the EDT, so this panel never blocks.
 */
public class LoginPanel extends JPanel {

    private final GameController controller;
    private final JTextField usernameField = new JTextField(16);
    private final JPasswordField passwordField = new JPasswordField(16);
    private final JButton loginButton = new JButton("Login");
    private final JButton registerButton = new JButton("Register");
    private final JLabel errorLabel = new JLabel(" ");

    public LoginPanel(GameController controller) {
        super(new GridBagLayout());
        this.controller = Objects.requireNonNull(controller, "controller");

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        //title
        JLabel titleLabel = new JLabel("Blackjack", JLabel.CENTER);
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 24f));
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.gridwidth = 2;
        add(titleLabel, gbc);

        // username
        gbc.gridwidth = 1;
        gbc.gridy = 1;
        gbc.gridx = 0;
        add(new JLabel("Username:"), gbc);
        gbc.gridx = 1;
        add(usernameField, gbc);

        // password
        gbc.gridy = 2;
        gbc.gridx = 0;
        add(new JLabel("Password:"), gbc);
        gbc.gridx = 1;
        add(passwordField, gbc);

        // buttons
        JPanel buttonRow = new JPanel();
        buttonRow.setOpaque(false);
        buttonRow.add(loginButton);
        buttonRow.add(registerButton);
        gbc.gridy = 3;
        gbc.gridx = 0;
        gbc.gridwidth = 2;
        add(buttonRow, gbc);


        //error label
        errorLabel.setForeground(Color.RED);
        errorLabel.setHorizontalAlignment(JLabel.CENTER);
        gbc.gridy = 4;
        gbc.gridx = 0;
        gbc.gridwidth = 2;
        add(errorLabel, gbc);

        loginButton.addActionListener(e -> submit(true));
        registerButton.addActionListener(e -> submit(false));
        passwordField.addActionListener(e -> submit(true)); // Enter submits login
    }

    /** Disables both buttons while a request is in flight. */
    public void setBusy(boolean busy) {
        loginButton.setEnabled(!busy);
        registerButton.setEnabled(!busy);
    }

    public void showError(String text) {
        errorLabel.setText(text == null||text.isBlank() ? " " : text);
    }

    /** Called when the login screen is shown again (e.g. after a lost connection). */
    public void reset() {
        passwordField.setText("");
        errorLabel.setText(" ");
        setBusy(false);
    }

    private void submit(boolean login) {
        String user = usernameField.getText().trim();
        if (user.isBlank()) {
            showError("Username cannot be blank.");
            return;
        }
        char[] pw = passwordField.getPassword();
        if (pw.length == 0) {
            showError("Password cannot be blank.");
            return;
        }
        setBusy(true);
        errorLabel.setText(" ");
        passwordField.setText("");

        try {
            if (login) {
                controller.login(user, pw);
            } else {
                controller.register(user, pw);
            }
        } catch (RuntimeException e) {
            Arrays.fill(pw, '\0'); 
            setBusy(false);
            throw e; 
        }
    }
}
