package com.ebanking.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.util.ArrayList;
import java.util.List;

/**
 * Bouton avec retour immédiat à l'appui (pas au relâchement) : léger rétrécissement
 * et assombrissement animés par ressort. L'action se déclenche au relâchement,
 * si le pointeur est encore sur le bouton (avec ~10 px de tolérance) — on peut annuler en glissant hors du bouton.
 */
public class Button extends JComponent {

    public enum Style { PRIMARY, SECONDARY, DESTRUCTIVE, PLAIN, GHOST }

    private static final int RING = 3; // place pour l'anneau de focus

    private String text;
    private Icons icon;
    private final Style style;
    private final boolean small;
    private boolean busy;
    private final List<Runnable> actions = new ArrayList<>();

    private boolean armed, inside;
    private final Spring press = new Spring(0, 0.25, 1.0, this::repaint);
    private final Spring hover = Spring.ui(0, this::repaint);
    private final Spring focus = Spring.ui(0, this::repaint);
    private double spin;
    private final Timer spinner = new Timer(16, e -> { spin += 9; repaint(); });

    public Button(String text, Style style) { this(text, null, style, false); }

    public Button(String text, Icons icon, Style style, boolean small) {
        this.text = com.ebanking.common.I18n.tr(text);
        this.icon = icon;
        this.style = style;
        this.small = small;
        setFocusable(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFont(Theme.font(small ? 13 : 15, Theme.SEMIBOLD));

        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (!isEnabled() || busy || !SwingUtilities.isLeftMouseButton(e)) return;
                armed = true; inside = true;
                press.velocity = 0;
                press.snap(1); // l'appui est visible instantanément
                // pas de prise de focus à la souris : l'anneau de focus ne sert qu'à la navigation clavier
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (!armed) return;
                Rectangle r = new Rectangle(-10, -10, getWidth() + 20, getHeight() + 20);
                boolean in = r.contains(e.getPoint());
                if (in != inside) { inside = in; press.setTarget(in ? 1 : 0); }
            }
            @Override public void mouseReleased(MouseEvent e) {
                if (!armed) return;
                armed = false;
                press.setTarget(0);
                if (inside) fire();
            }
            @Override public void mouseEntered(MouseEvent e) { if (isEnabled()) hover.setTarget(1); }
            @Override public void mouseExited(MouseEvent e) { hover.setTarget(0); }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { focus.setTarget(1); }
            @Override public void focusLost(FocusEvent e) { focus.setTarget(0); }
        });
        addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if ((e.getKeyCode() == KeyEvent.VK_SPACE || e.getKeyCode() == KeyEvent.VK_ENTER) && isEnabled() && !busy) {
                    press.snap(1);
                }
            }
            @Override public void keyReleased(KeyEvent e) {
                if ((e.getKeyCode() == KeyEvent.VK_SPACE || e.getKeyCode() == KeyEvent.VK_ENTER) && press.value > 0) {
                    press.setTarget(0);
                    fire();
                }
            }
        });
    }

    public static Button primary(String text) { return new Button(text, Style.PRIMARY); }
    public static Button secondary(String text) { return new Button(text, Style.SECONDARY); }

    public Button onClick(Runnable r) { actions.add(r); return this; }

    public void doClick() { fire(); }

    private void fire() {
        if (!isEnabled() || busy) return;
        for (Runnable r : new ArrayList<>(actions)) r.run();
    }

    public void setText(String t) { text = com.ebanking.common.I18n.tr(t); revalidate(); repaint(); }

    /** Affiche un indicateur d'activité pendant un appel serveur. */
    public void setBusy(boolean b) {
        busy = b;
        if (b) spinner.start(); else spinner.stop();
        setCursor(Cursor.getPredefinedCursor(b ? Cursor.WAIT_CURSOR : Cursor.HAND_CURSOR));
        repaint();
    }

    public boolean isBusy() { return busy; }

    @Override public void setEnabled(boolean b) { super.setEnabled(b); repaint(); }

    @Override public Dimension getPreferredSize() {
        if (isPreferredSizeSet()) return super.getPreferredSize();
        FontMetrics fm = getFontMetrics(getFont());
        int h = small ? 32 : 44;
        int w = (text == null ? 0 : fm.stringWidth(text)) + (small ? 28 : 40);
        if (icon != null) w += (small ? 16 : 18) + (text == null || text.isEmpty() ? 0 : 8);
        if (text == null || text.isEmpty()) w = h;
        return new Dimension(w + RING * 2, h + RING * 2);
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = Theme.hq(g0);
        int w = getWidth() - RING * 2, h = getHeight() - RING * 2;
        int radius = small ? h : 24; // petits boutons en pilule, grands en rectangle arrondi
        double p = press.value;

        // retour visuel : léger rétrécissement autour du centre
        double scale = 1 - 0.035 * p;
        AffineTransform at = g.getTransform();
        g.translate(getWidth() / 2.0, getHeight() / 2.0);
        g.scale(scale, scale);
        g.translate(-getWidth() / 2.0, -getHeight() / 2.0);

        Color bg, fg;
        switch (style) {
            case PRIMARY: bg = Theme.ACCENT; fg = Color.WHITE; break;
            case DESTRUCTIVE: bg = Theme.RED; fg = Color.WHITE; break;
            case SECONDARY: bg = Theme.alpha(Theme.ACCENT, 0.11); fg = Theme.ACCENT; break;
            case GHOST: bg = new Color(0, 0, 0, 0); fg = Theme.LABEL; break;
            default: bg = new Color(0, 0, 0, 0); fg = Theme.ACCENT;
        }
        if (!isEnabled()) {
            bg = style == Style.PRIMARY || style == Style.DESTRUCTIVE ? Theme.FILL_STRONG : bg;
            fg = Theme.TERTIARY;
        } else {
            if (style == Style.GHOST || style == Style.PLAIN) {
                bg = Theme.alpha(Theme.OVERLAY, (Theme.dark ? 0.08 : 0.05) * hover.value + 0.08 * p);
            } else {
                bg = Theme.mix(bg, Color.BLACK, 0.06 * hover.value + 0.14 * p);
            }
        }

        if (focus.value > 0.01 && isEnabled()) {
            g.setColor(Theme.alpha(Theme.ACCENT, 0.35 * focus.value));
            g.setStroke(new BasicStroke(RING));
            g.drawRoundRect(RING / 2, RING / 2, w + RING, h + RING, radius + RING, radius + RING);
        }
        g.setColor(bg);
        g.fillRoundRect(RING, RING, w, h, radius, radius);

        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        if (busy) {
            int s = small ? 14 : 18;
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(Theme.alpha(fg, 0.9));
            g.draw(new Arc2D.Double(RING + (w - s) / 2.0, RING + (h - s) / 2.0, s, s, -spin, 270, Arc2D.OPEN));
        } else {
            int iconS = small ? 16 : 18;
            int tw = text == null ? 0 : fm.stringWidth(text);
            int total = tw + (icon != null ? iconS + (tw > 0 ? 8 : 0) : 0);
            int x = RING + (w - total) / 2;
            boolean rtl = com.ebanking.common.I18n.rtl();
            if (icon != null) {
                // en arabe, l'icône passe après le texte (à droite de la lecture : à gauche à l'écran)
                int ix = rtl ? x + total - iconS : x;
                icon.paint(g, ix, RING + (h - iconS) / 2.0, iconS, fg);
                if (!rtl) x += iconS + 8;
            }
            if (text != null) {
                g.setColor(fg);
                g.drawString(text, x, RING + (h - fm.getHeight()) / 2 + fm.getAscent());
            }
        }
        g.setTransform(at);
        g.dispose();
    }
}
