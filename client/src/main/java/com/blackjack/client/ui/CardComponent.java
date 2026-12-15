package com.blackjack.client.ui;

import com.blackjack.engine.card.Card;
import com.blackjack.engine.card.Rank;
import com.blackjack.engine.card.Suit;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.JComponent;

/**
 * Draws one card face, or the back when the label is null .
 */
public class CardComponent extends JComponent {

    private static final int WIDTH = 70;
    private static final int HEIGHT = 100;
    private static final int ARC = 12;   // corner rounding

    private static final Color RED = new Color(198, 32, 48);
    private static final Color BLACK = new Color(28, 28, 34);
    private static final Color FACE_TOP = Color.WHITE;
    private static final Color FACE_BOTTOM = new Color(244, 242, 236);
    private static final Color OUTLINE = new Color(150, 150, 160);
    private static final Color BACK_DARK = new Color(22, 52, 120);
    private static final Color BACK_LIGHT = new Color(48, 92, 178);

    private static final Font RANK_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 14);
    private static final Font FACE_FONT = new Font(Font.SERIF, Font.BOLD, 30);

    private final String label;  // e.g. "QH", "10S"; null = face down

    public CardComponent(String label) {
        this.label = label;
        setToolTipText(label == null ? "Face down" : label);
    }

    public String label() {
        return label;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(WIDTH, HEIGHT);
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            // Scale the 70×100 design to fit the component, keeping its shape, centred.
            double scale = Math.min(getWidth() / (double) WIDTH, getHeight() / (double) HEIGHT);
            g2.translate((getWidth() - WIDTH * scale) / 2, (getHeight() - HEIGHT * scale) / 2);
            g2.scale(scale, scale);

            if (label == null) {
                paintBack(g2);
            } else {
                paintFace(g2, Card.fromLabel(label));
            }
        } finally {
            g2.dispose();
        }
    }

    // ================================================================== face

    private void paintFace(Graphics2D g2, Card card) {
        Shape outline = new RoundRectangle2D.Double(0.5, 0.5, WIDTH - 1, HEIGHT - 1, ARC, ARC);
        g2.setPaint(new GradientPaint(0, 0, FACE_TOP, 0, HEIGHT, FACE_BOTTOM));
        g2.fill(outline);
        g2.setColor(OUTLINE);
        g2.setStroke(new BasicStroke(1f));
        g2.draw(outline);

        Color ink = card.suit().isRed() ? RED : BLACK;
        Rank rank = card.rank();
        Suit suit = card.suit();

        if (rank.isFaceCard()) {
            paintCourtCard(g2, rank, suit, ink);
        } else if (rank.isAce()) {
            fillSuit(g2, suit, WIDTH / 2.0, HEIGHT / 2.0, 34, false, ink);
        } else {
            paintPips(g2, rank.baseValue(), suit, ink);
        }

        // Corner indices last, so nothing covers them: top-left, then bottom-right upside down.
        paintCorner(g2, rank, suit, ink);
        AffineTransform saved = g2.getTransform();
        g2.rotate(Math.PI, WIDTH / 2.0, HEIGHT / 2.0);
        paintCorner(g2, rank, suit, ink);
        g2.setTransform(saved);
    }

    /** Rank above a small suit, in the top-left corner. */
    private static void paintCorner(Graphics2D g2, Rank rank, Suit suit, Color ink) {
        String text = rank.label();
        g2.setFont(RANK_FONT);
        FontMetrics fm = g2.getFontMetrics();
        int textWidth = fm.stringWidth(text);
        double centreX = 10;

        g2.setColor(ink);
        if (text.length() > 1) {
            // "10" is wide: squeeze it a little so it fits the corner
            AffineTransform saved = g2.getTransform();
            g2.translate(centreX, 0);
            g2.scale(0.78, 1);
            g2.drawString(text, -textWidth / 2f, 16);
            g2.setTransform(saved);
        } else {
            g2.drawString(text, (float) (centreX - textWidth / 2.0), 16);
        }
        fillSuit(g2, suit, centreX, 25, 10, false, ink);
    }

    /** Classic pip layouts for 2–10, as (column, row) positions. Bottom-half pips point down. */
    private static void paintPips(Graphics2D g2, int count, Suit suit, Color ink) {
        final double l = 0.37, c = 0.5, r = 0.63;    // columns, as a fraction of the width
        double[][] pips = switch (count) {
            case 2 -> new double[][] {{c, .21}, {c, .79}};
            case 3 -> new double[][] {{c, .21}, {c, .5}, {c, .79}};
            case 4 -> new double[][] {{l, .21}, {r, .21}, {l, .79}, {r, .79}};
            case 5 -> new double[][] {{l, .21}, {r, .21}, {c, .5}, {l, .79}, {r, .79}};
            case 6 -> new double[][] {{l, .21}, {r, .21}, {l, .5}, {r, .5}, {l, .79}, {r, .79}};
            case 7 -> new double[][] {{l, .21}, {r, .21}, {c, .35}, {l, .5}, {r, .5}, {l, .79}, {r, .79}};
            case 8 -> new double[][] {{l, .21}, {r, .21}, {c, .35}, {l, .5}, {r, .5}, {c, .65},
                                      {l, .79}, {r, .79}};
            case 9 -> new double[][] {{l, .21}, {r, .21}, {l, .4}, {r, .4}, {c, .5}, {l, .6}, {r, .6},
                                      {l, .79}, {r, .79}};
            default -> new double[][] {{l, .21}, {r, .21}, {c, .3}, {l, .4}, {r, .4}, {l, .6}, {r, .6},
                                       {c, .7}, {l, .79}, {r, .79}};
        };
        double size = count >= 9 ? 11.5 : 12.5;
        for (double[] p : pips) {
            fillSuit(g2, suit, p[0] * WIDTH, p[1] * HEIGHT, size, p[1] > 0.5, ink);
        }
    }

    /** J, Q, K: a tinted frame with a big letter and two small suits. */
    private static void paintCourtCard(Graphics2D g2, Rank rank, Suit suit, Color ink) {
        double x = 18, y = 14, w = WIDTH - 36, h = HEIGHT - 28;
        Shape frame = new RoundRectangle2D.Double(x, y, w, h, 6, 6);
        Color tint = suit.isRed() ? new Color(252, 228, 230) : new Color(226, 230, 242);
        g2.setPaint(new GradientPaint(0, (float) y, tint, 0, (float) (y + h), Color.WHITE));
        g2.fill(frame);
        g2.setColor(new Color(ink.getRed(), ink.getGreen(), ink.getBlue(), 150));
        g2.setStroke(new BasicStroke(1.2f));
        g2.draw(frame);

        g2.setColor(ink);
        g2.setFont(FACE_FONT);
        FontMetrics fm = g2.getFontMetrics();
        String text = rank.label();
        g2.drawString(text, (float) (WIDTH / 2.0 - fm.stringWidth(text) / 2.0),
                (float) (HEIGHT / 2.0 + fm.getAscent() / 2.0 - 4));

        fillSuit(g2, suit, x + 8, y + 9, 9, false, ink);
        fillSuit(g2, suit, x + w - 8, y + h - 9, 9, true, ink);
    }

    // ================================================================== back

    private static void paintBack(Graphics2D g2) {
        Shape outline = new RoundRectangle2D.Double(0.5, 0.5, WIDTH - 1, HEIGHT - 1, ARC, ARC);
        g2.setPaint(new GradientPaint(0, 0, BACK_LIGHT, WIDTH, HEIGHT, BACK_DARK));
        g2.fill(outline);

        // inner panel with a diamond lattice
        Shape inner = new RoundRectangle2D.Double(5, 5, WIDTH - 10, HEIGHT - 10, 8, 8);
        Shape oldClip = g2.getClip();
        g2.clip(inner);
        g2.setColor(new Color(255, 255, 255, 55));   // a little stronger now it's the only pattern
        g2.setStroke(new BasicStroke(1f));
        for (int i = -HEIGHT; i < WIDTH + HEIGHT; i += 8) {
            g2.drawLine(i, 0, i + HEIGHT, HEIGHT);
            g2.drawLine(i, 0, i - HEIGHT, HEIGHT);
        }
        g2.setClip(oldClip);

        g2.setColor(new Color(255, 255, 255, 200));
        g2.setStroke(new BasicStroke(1.5f));
        g2.draw(inner);

        g2.setColor(BACK_DARK.darker());
        g2.setStroke(new BasicStroke(1f));
        g2.draw(outline);
    }

    // ================================================================== suit shapes

    private static void fillSuit(Graphics2D g2, Suit suit, double cx, double cy, double size,
                                 boolean upsideDown, Color color) {
        g2.setColor(color);
        g2.fill(suitShape(suit, cx, cy, size, upsideDown));
    }

    /** A suit symbol about {@code size} pixels tall, centred on (cx, cy). */
    static Shape suitShape(Suit suit, double cx, double cy, double size, boolean upsideDown) {
        Shape unit = switch (suit) {          // each one fits in a 1×1 box centred on (0, 0)
            case HEARTS -> heart();
            case DIAMONDS -> diamond();
            case SPADES -> spade();
            case CLUBS -> club();
        };
        AffineTransform t = new AffineTransform();
        t.translate(cx, cy);
        t.scale(size, size);
        if (upsideDown) {
            t.rotate(Math.PI);
        }
        return t.createTransformedShape(unit);
    }

    private static Shape heart() {
        Path2D p = new Path2D.Double();
        p.moveTo(0, -0.22);
        p.curveTo(0, -0.5, -0.5, -0.5, -0.5, -0.16);
        p.curveTo(-0.5, 0.12, -0.16, 0.26, 0, 0.5);
        p.curveTo(0.16, 0.26, 0.5, 0.12, 0.5, -0.16);
        p.curveTo(0.5, -0.5, 0, -0.5, 0, -0.22);
        p.closePath();
        return p;
    }

    private static Shape diamond() {
        Path2D p = new Path2D.Double();
        p.moveTo(0, -0.5);
        p.curveTo(0.12, -0.3, 0.26, -0.14, 0.4, 0);
        p.curveTo(0.26, 0.14, 0.12, 0.3, 0, 0.5);
        p.curveTo(-0.12, 0.3, -0.26, 0.14, -0.4, 0);
        p.curveTo(-0.26, -0.14, -0.12, -0.3, 0, -0.5);
        p.closePath();
        return p;
    }

    private static Shape spade() {
        // an upside-down heart for the blade...
        Path2D blade = new Path2D.Double();
        blade.moveTo(0, -0.5);
        blade.curveTo(0.16, -0.26, 0.5, -0.12, 0.5, 0.12);
        blade.curveTo(0.5, 0.4, 0.08, 0.42, 0, 0.18);
        blade.curveTo(-0.08, 0.42, -0.5, 0.4, -0.5, 0.12);
        blade.curveTo(-0.5, -0.12, -0.16, -0.26, 0, -0.5);
        blade.closePath();
        Area a = new Area(blade);
        a.add(new Area(stem()));   // ...plus a flared stem
        return a;
    }

    private static Shape club() {
        double r = 0.22;
        Area a = new Area(new Ellipse2D.Double(-r, -0.5, 2 * r, 2 * r));          // top leaf
        a.add(new Area(new Ellipse2D.Double(-0.48, -0.12, 2 * r, 2 * r)));        // left leaf
        a.add(new Area(new Ellipse2D.Double(0.48 - 2 * r, -0.12, 2 * r, 2 * r))); // right leaf
        a.add(new Area(new Ellipse2D.Double(-0.12, -0.14, 0.24, 0.24)));          // fill the middle
        a.add(new Area(stem()));
        return a;
    }

    private static Shape stem() {
        Path2D s = new Path2D.Double();
        s.moveTo(-0.05, 0.08);
        s.lineTo(0.05, 0.08);
        s.curveTo(0.06, 0.3, 0.12, 0.42, 0.2, 0.5);
        s.lineTo(-0.2, 0.5);
        s.curveTo(-0.12, 0.42, -0.06, 0.3, -0.05, 0.08);
        s.closePath();
        return s;
    }
}
