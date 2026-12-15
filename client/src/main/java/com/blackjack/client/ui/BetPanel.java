package com.blackjack.client.ui;

import com.blackjack.client.controller.GameController;
import java.awt.Color;
import java.awt.FlowLayout;
import java.text.ParseException;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

/** Balance display and bet entry */
public class BetPanel extends JPanel {

    private static final int MIN_BET = 10;
    private static final int MAX_BET = 500;
    private static final int STEP = 2;   // even bets, so a 3:2 blackjack pays whole chips

    private final GameController controller;
    private final JLabel balanceLabel = new JLabel();
    private final SpinnerNumberModel amountModel = new SpinnerNumberModel(MIN_BET, MIN_BET, MAX_BET, STEP);
    private final JSpinner amountSpinner = new JSpinner(amountModel);
    private final JButton plus10 = new JButton("+10");
    private final JButton plus50 = new JButton("+50");
    private final JButton plus100 = new JButton("+100");
    private final JButton placeBetButton = new JButton("Place Bet");

    private long balance;

    public BetPanel(GameController controller) {
        super(new FlowLayout());
        this.controller = controller;
        setOpaque(false);
        balanceLabel.setForeground(Color.WHITE);   // readable on the green felt

        add(balanceLabel);
        add(amountSpinner);
        add(plus10);
        add(plus50);
        add(plus100);
        add(placeBetButton);

        plus10.addActionListener(e -> addToBet(10));
        plus50.addActionListener(e -> addToBet(50));
        plus100.addActionListener(e -> addToBet(100));
        placeBetButton.addActionListener(e -> placeBet());
        
        setBalance(0);
    }

    public void setBalance(long chips) {
        this.balance = chips;
        balanceLabel.setText("Balance: " + chips);    
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        amountSpinner.setEnabled(enabled);
        plus10.setEnabled(enabled);
        plus50.setEnabled(enabled);
        plus100.setEnabled(enabled);
        placeBetButton.setEnabled(enabled);
    }

    /** Adds to the spinner, capped at MAX_BET. */
    private void addToBet(int amount) {
        commitTypedText();   // add to what's in the box, even if it was just typed
        int current = ((Number) amountModel.getValue()).intValue();
        amountModel.setValue(Math.min(MAX_BET, current + amount));
    }

    private void placeBet() {
        
        if (!commitTypedText()) {
            warn("Enter a number between " + MIN_BET + " and " + MAX_BET + ".");
            return;
        }
        long amount = ((Number) amountModel.getValue()).longValue();
        if (amount % 2 != 0) {   // the arrows step by 2, but typing can give an odd number
            warn("Bets must be an even number.");
            return;
        }
        if (amount > balance) {
            warn("Not enough chips");
            return;
        }
        setEnabled(false);   // no second bet from a double click; TablePanel.render re-enables
        controller.placeBet(amount);
    }

    /** Pushes the typed text into the model. False (and the old value restored) if it's invalid. */
    private boolean commitTypedText() {
        try {
            amountSpinner.commitEdit();
            return true;
        } catch (ParseException e) {
            // out of range or not a number: put the last good value back in the box
            ((JSpinner.DefaultEditor) amountSpinner.getEditor()).getTextField().setValue(amountModel.getValue());
            return false;
        }
    }

    private void warn(String text) {
        JOptionPane.showMessageDialog(this, text, "Invalid Bet", JOptionPane.WARNING_MESSAGE);
    }
}
