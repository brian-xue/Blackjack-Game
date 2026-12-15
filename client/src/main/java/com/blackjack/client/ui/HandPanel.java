package com.blackjack.client.ui;

import com.blackjack.engine.hand.HandStatus;
import com.blackjack.engine.rules.Outcome;
import com.blackjack.protocol.HandView;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.LineBorder;

/** One hand of cards with its value, bet and outcome */
public class HandPanel extends JPanel {

    /** A player's hand.  */
    public HandPanel(HandView hand, boolean active) {
        super(new FlowLayout(FlowLayout.LEFT));
        setOpaque(false);

        List<String> cards = hand.cards();
        if (cards != null){
            for (String cardLabel : cards) {
                add(new CardComponent(cardLabel));
            }
        }
        String infoText = formatPlayerInfo(hand);
        if (!infoText.isEmpty()){
            JLabel infoLabel = new JLabel(infoText);
            infoLabel.setForeground(Color.WHITE);
            infoLabel.setFont(infoLabel.getFont().deriveFont(Font.BOLD,13f));
            add(infoLabel);
        }
        if (hand.outcome()!=null){
            JLabel badge = createOutcomeBadge(hand.outcome());
            add(badge);
        }
        if (active){
            setBorder(new LineBorder(Color.YELLOW, 3));
        } else {
            setBorder(BorderFactory.createEmptyBorder(3, 3, 3, 3));
        }
    }

    /** The dealer's hand. A null card is the hidden hole card; value is null while it's hidden. */
    public HandPanel(List<String> cards, Integer value) {
        super(new FlowLayout(FlowLayout.LEFT));   // super(...) must come first
        setOpaque(false);
        if (cards != null  && !cards.isEmpty()){
            for (String cardLabel : cards) {
                add(new CardComponent(cardLabel));
            }

            String valText = (value != null) ? String.valueOf(value) : "?";
            JLabel valueLabel = new JLabel(valText);
            valueLabel.setForeground(Color.WHITE);
            valueLabel.setFont(valueLabel.getFont().deriveFont(Font.BOLD,13f));
            add(valueLabel);
        }

    }

    // helpers
    private static String formatPlayerInfo(HandView hand) {
        boolean hasCards = hand.cards() != null && !hand.cards().isEmpty();
        String betPart = "bet "+ hand.bet();

        if (!hasCards){
            return hand.bet() > 0 ? betPart : "";
        }

        // A natural is named instead of shown as "soft 21". "soft" only matters below 21,
        // where it tells the player another card can't bust them.
        String valuePart = hand.status() == HandStatus.BLACKJACK ? "Blackjack"
                : (hand.soft() && hand.value() < 21 ? "soft " : "") + hand.value();
        String text = valuePart + " · " + betPart;

        // Until the round is settled there is no outcome badge, so show how the hand ended.
        String tag = hand.outcome() == null ? statusTag(hand.status()) : "";
        return tag.isEmpty() ? text : text + " · " + tag;
    }

    /** A short tag for hands that are already decided before settlement; "" for the rest. */
    private static String statusTag(HandStatus status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case BUST -> "BUST";
            case DOUBLED -> "doubled";
            case SURRENDERED -> "surrendered";
            default -> "";   // ACTIVE, STOOD, BLACKJACK (already in the value), SETTLED
        };
    }

    private static JLabel createOutcomeBadge(Outcome outcome) {
        JLabel badge = new JLabel(outcomeText(outcome));
        badge.setOpaque(true);
        badge.setBackground(outcomeColor(outcome));
        badge.setForeground(Color.WHITE);
        badge.setFont(badge.getFont().deriveFont(Font.BOLD, 12f)); 
        badge.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
        return badge;
    }

    private static String outcomeText(Outcome o) {
        return switch (o) {
            case BLACKJACK -> "Blackjack!";
            case WIN -> "Win";
            case PUSH -> "Push";
            case LOSS -> "Lose";
            case BUST -> "Bust";
            case SURRENDER -> "Surrendered";
        };
    }

    private static Color outcomeColor(Outcome o) {
        return switch (o) {
            case BLACKJACK, WIN -> Color.GREEN.darker();
            case PUSH -> Color.GRAY;
            case LOSS, BUST, SURRENDER -> Color.RED.darker();
        };
    }
}
