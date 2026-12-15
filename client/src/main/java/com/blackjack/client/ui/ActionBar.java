package com.blackjack.client.ui;

import com.blackjack.client.controller.GameController;
import com.blackjack.engine.rules.Action;
import java.awt.FlowLayout;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.JPanel;

/** Hit / Stand / Double / Split / Surrender buttons */
public class ActionBar extends JPanel {

    private final GameController controller;
    private final Map<Action, JButton> buttons = new EnumMap<>(Action.class);

    public ActionBar(GameController controller) {
        super(new FlowLayout());
        this.controller = controller;
        setOpaque(false);

        for (Action a : Action.values()) {
            JButton b = new JButton(label(a));
            b.addActionListener(e -> {
                disableAll();
                controller.act(a);
            });
            buttons.put(a, b);
            add(b);
        }
        disableAll();
    }

    /** Enables exactly these buttons (called from TablePanel.render with your legal actions). */
    public void setEnabledActions(Set<Action> enabled) {
        Set<Action> safeEnabled = enabled != null ? enabled : Set.of();
        buttons.forEach((a, b) -> b.setEnabled(safeEnabled.contains(a)));
    }

    /** After a click: stops a double click from sending two actions before the next snapshot. */
    private void disableAll() {
        buttons.values().forEach(b -> b.setEnabled(false));
    }

    private static String label(Action a) {
        return switch (a) {
            case HIT -> "Hit";
            case STAND -> "Stand";
            case DOUBLE_DOWN -> "Double";
            case SPLIT -> "Split";
            case SURRENDER -> "Surrender";
        };
    }
}
