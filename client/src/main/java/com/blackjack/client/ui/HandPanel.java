package com.blackjack.client.ui;

import com.blackjack.engine.hand.HandStatus;
import com.blackjack.engine.rules.Outcome;
import com.blackjack.protocol.HandView;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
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
        // cards on top, "value · bet" and the outcome badge on a line underneath, so nothing
        // wraps out of sight when a seat column is narrow (4 players, 3+ cards)
        super(new BorderLayout(0, 4));
        setOpaque(false);

        List<String> cards = hand.cards();
        if (cards != null && !cards.isEmpty()){
            CardRow row = new CardRow();
            for (String cardLabel : cards) {
                row.addCard(new CardComponent(cardLabel));
            }
            add(row, BorderLayout.CENTER);
        }
        JPanel infoRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        infoRow.setOpaque(false);
        String infoText = formatPlayerInfo(hand);
        if (!infoText.isEmpty()){
            JLabel infoLabel = new JLabel(infoText);
            infoLabel.setForeground(Color.WHITE);
            infoLabel.setFont(infoLabel.getFont().deriveFont(Font.BOLD,13f));
            infoRow.add(infoLabel);
        }
        if (hand.outcome()!=null){
            JLabel badge = createOutcomeBadge(hand.outcome());
            infoRow.add(badge);
        }
        if (infoRow.getComponentCount() > 0) {
            add(infoRow, BorderLayout.SOUTH);
        }
        // 3 px either way, plus 3 px of padding inside, so the hand doesn't shift when highlighted
        if (active){
            setBorder(BorderFactory.createCompoundBorder(new LineBorder(Color.YELLOW, 3),
                    BorderFactory.createEmptyBorder(3, 3, 3, 3)));
        } else {
            setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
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

    /**
     * Lays cards side by side with a small gap; if the row is too narrow for that, the cards
     * overlap (each one still shows its left edge with the rank and suit), like a dealt hand.
     */
    private static final class CardRow extends JPanel {
        private static final int GAP = 6;
        private static final int MIN_SHOWN = 22;   // px of each covered card still visible

        private final List<CardComponent> dealt = new java.util.ArrayList<>();   // deal order

        CardRow() {
            super(null);
            setOpaque(false);
        }

        void addCard(CardComponent card) {
            dealt.add(card);
            add(card, 0);   // index 0 is painted on top, so the newest card covers the older ones
        }

        private Dimension cardSize() {
            return dealt.get(0).getPreferredSize();
        }

        @Override
        public Dimension getPreferredSize() {
            if (dealt.isEmpty()) {
                return new Dimension(0, 0);
            }
            int n = dealt.size();
            Dimension card = cardSize();
            return new Dimension(n * card.width + (n - 1) * GAP, card.height);
        }

        @Override
        public Dimension getMinimumSize() {
            if (dealt.isEmpty()) {
                return new Dimension(0, 0);
            }
            Dimension card = cardSize();
            return new Dimension(card.width + (dealt.size() - 1) * MIN_SHOWN, card.height);
        }

        @Override
        public void doLayout() {
            if (dealt.isEmpty()) {
                return;
            }
            int n = dealt.size();
            Dimension card = cardSize();
            int step = card.width + GAP;
            if (n > 1 && getWidth() > 0 && n * card.width + (n - 1) * GAP > getWidth()) {
                step = Math.max(MIN_SHOWN, (getWidth() - card.width) / (n - 1));
            }
            for (int i = 0; i < n; i++) {
                dealt.get(i).setBounds(i * step, 0, card.width, card.height);
            }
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
