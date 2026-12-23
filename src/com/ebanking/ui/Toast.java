package com.ebanking.ui;

import javax.swing.*;
import java.awt.*;

/**
 * Notification éphémère en haut de la fenêtre : elle se matérialise (opacité + échelle)
 * en descendant, et repart par le même chemin. Une nouvelle notification remplace la précédente.
 */
public class Toast extends JComponent {

    private final JRootPane root;
    private String text = "";
    private String sub;
    private Icons icon = Icons.CHECK;
    private Color tint = Theme.GREEN;
    private final Spring appear = new Spring(0, 0.4, 0.86, this::reposition).onSettle(this::settled);
    private final Timer hideTimer = new Timer(2800, e -> appear.setTarget(0));

    private Toast(JRootPane root) {
        this.root = root;
        hideTimer.setRepeats(false);
        setFont(Theme.font(14, Theme.SEMIBOLD));
    }

    public static void success(Component anyChild, String text) { of(anyChild).show(text, Icons.CHECK, Theme.GREEN); }
    public static void error(Component anyChild, String text) { of(anyChild).show(text, Icons.ALERT, Theme.RED); }
    public static void info(Component anyChild, String text) { of(anyChild).show(text, Icons.CHAT, Theme.ACCENT); }

    /** Notification en deux lignes (titre + détail), affichée plus longtemps. */
    public static void notify(Component anyChild, String title, String detail, Icons icon, Color tint) {
        of(anyChild).show(title, detail, icon, tint, 5000);
    }

    private static Toast of(Component c) {
        JRootPane root = SwingUtilities.getRootPane(c);
        Object t = root.getClientProperty("toast");
        if (t == null) {
            t = new Toast(root);
            root.putClientProperty("toast", t);
        }
        return (Toast) t;
    }

    private void show(String text, Icons icon, Color tint) { show(text, null, icon, tint, 2800); }

    private void show(String text, String sub, Icons icon, Color tint, int millis) {
        this.sub = sub == null || sub.isEmpty() ? null : com.ebanking.common.I18n.tr(sub);
        hideTimer.setInitialDelay(millis);
        this.text = com.ebanking.common.I18n.tr(text);
        this.icon = icon;
        this.tint = tint;
        JLayeredPane lp = root.getLayeredPane();
        if (getParent() != lp) lp.add(this, JLayeredPane.POPUP_LAYER);
        reposition();
        appear.setTarget(1);
        hideTimer.restart();
    }

    private static final Font SUB_FONT = Theme.font(13, Theme.REGULAR);

    private int height() { return sub == null ? 46 : 58; }

    private static String fit(String t, FontMetrics fm, int max) {
        if (fm.stringWidth(t) <= max) return t;
        while (t.length() > 1 && fm.stringWidth(t + "…") > max) t = t.substring(0, t.length() - 1);
        return t + "…";
    }

    private void settled() {
        if (appear.value <= 0 && getParent() != null) {
            Container p = getParent();
            p.remove(this);
            p.repaint();
        }
    }

    private void reposition() {
        if (getParent() == null) return;
        FontMetrics fm = getFontMetrics(getFont());
        int tw = fm.stringWidth(text);
        if (sub != null) tw = Math.max(tw, getFontMetrics(SUB_FONT).stringWidth(sub));
        int w = Math.min(Math.min(root.getWidth() - 40, 560), tw + 76);
        int h = height();
        int x = (root.getWidth() - w) / 2;
        int y = (int) Math.round(18 + (appear.value - 1) * 30);
        setBounds(x - 20, y - 10, w + 40, h + 30);
        getParent().repaint();
    }

    @Override protected void paintComponent(Graphics g0) {
        double p = Math.max(0, Math.min(1, appear.value));
        if (p <= 0.001) return;
        Graphics2D g = Theme.hq(g0);
        int w = getWidth() - 40, h = height();
        double s = 0.9 + 0.1 * Math.min(1, appear.value);
        g.translate(getWidth() / 2.0, 10 + h / 2.0);
        g.scale(s, s);
        g.translate(-w / 2.0, -h / 2.0);
        g.setComposite(AlphaComposite.SrcOver.derive((float) p));
        Theme.shadow(g, 0, 0, w, h, h, 10, 0.22);
        g.setColor(Theme.TOAST);
        int r = Math.min(h, 46);
        g.fillRoundRect(0, 0, w, h, r, r);
        g.setColor(new Color(255, 255, 255, 30));
        g.drawRoundRect(0, 0, w - 1, h - 1, r, r);
        g.setColor(tint);
        int cy = (h - 26) / 2;
        g.fillOval(Settings.x(10, 26, w), cy, 26, 26);
        icon.paint(g, Settings.x(15, 16, w), cy + 5, 16, Color.WHITE);
        g.setFont(getFont());
        g.setColor(Color.WHITE);
        FontMetrics fm = g.getFontMetrics();
        String t1 = fit(text, fm, w - 62);
        if (sub == null) {
            g.drawString(t1, Settings.x(46, fm.stringWidth(t1), w), (h - fm.getHeight()) / 2 + fm.getAscent());
        } else {
            g.drawString(t1, Settings.x(46, fm.stringWidth(t1), w), 10 + fm.getAscent());
            g.setFont(SUB_FONT);
            g.setColor(new Color(255, 255, 255, 190));
            FontMetrics f2 = g.getFontMetrics();
            String t2 = fit(sub, f2, w - 62);
            g.drawString(t2, Settings.x(46, f2.stringWidth(t2), w), h - 10 - f2.getDescent());
        }
        g.dispose();
    }
}
