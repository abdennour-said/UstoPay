package com.ebanking.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Contrôle segmenté : la pastille glisse vers l'option choisie avec un ressort (interruptible). */
public class Segmented extends JComponent {

    private final String[] options;
    private int selected;
    private final Spring thumb;
    private final List<IntConsumer> listeners = new ArrayList<>();
    private int pressed = -1;

    public Segmented(int selected, String... options) { this(selected, false, options); }

    /** @param raw true : options affichées telles quelles (ex. noms des langues), sans traduction */
    protected Segmented(int selected, boolean raw, String... options) {
        this.options = new String[options.length];
        for (int i = 0; i < options.length; i++) this.options[i] = raw ? options[i] : com.ebanking.common.I18n.tr(options[i]);
        this.selected = selected;
        this.thumb = new Spring(selected, 0.32, 1.0, this::repaint);
        setFont(Theme.font(13, Theme.SEMIBOLD));
        setFocusable(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { pressed = indexAt(e.getX()); repaint(); }
            @Override public void mouseReleased(MouseEvent e) {
                int i = indexAt(e.getX());
                if (i == pressed && contains(e.getPoint())) setSelected(i);
                pressed = -1;
                repaint();
            }
        });
        addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                int d = com.ebanking.common.I18n.rtl() ? -1 : 1;
                if (e.getKeyCode() == KeyEvent.VK_LEFT) setSelected(Math.max(0, Math.min(options.length - 1, Segmented.this.selected - d)));
                if (e.getKeyCode() == KeyEvent.VK_RIGHT) setSelected(Math.max(0, Math.min(options.length - 1, Segmented.this.selected + d)));
            }
        });
    }

    private int indexAt(int x) {
        int i = (int) ((x - 2) / ((getWidth() - 4) / (double) options.length));
        i = Math.max(0, Math.min(options.length - 1, i));
        return visual(i);
    }

    /** En arabe, les options se lisent de droite à gauche. */
    private int visual(int i) { return com.ebanking.common.I18n.rtl() ? options.length - 1 - i : i; }

    public int getSelected() { return selected; }

    public void setSelected(int i) {
        if (i == selected) return;
        selected = i;
        thumb.setTarget(i);
        for (IntConsumer l : listeners) l.accept(i);
        repaint();
    }

    public Segmented onChange(IntConsumer l) { listeners.add(l); return this; }

    @Override public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        int w = 0;
        for (String o : options) w = Math.max(w, fm.stringWidth(o));
        return new Dimension((w + 32) * options.length + 4, 34);
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = Theme.hq(g0);
        int w = getWidth(), h = getHeight();
        g.setColor(Theme.TRACK);
        g.fillRoundRect(0, 0, w, h, 18, 18);

        double segW = (w - 4) / (double) options.length;
        double tv = com.ebanking.common.I18n.rtl() ? options.length - 1 - thumb.value : thumb.value;
        int tx = (int) Math.round(2 + tv * segW);
        Theme.shadow(g, tx, 2, (int) segW, h - 4, 14, 3, 0.10);
        g.setColor(Theme.THUMB);
        g.fillRoundRect(tx, 2, (int) Math.round(segW), h - 4, 14, 14);

        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        for (int i = 0; i < options.length; i++) {
            double closeness = 1 - Math.min(1, Math.abs(thumb.value - i));
            Color c = Theme.mix(Theme.SECONDARY, Theme.LABEL, closeness);
            if (i == pressed && i != selected) c = Theme.alpha(c, 0.55);
            g.setColor(c);
            String s = options[i];
            int x = (int) Math.round(2 + visual(i) * segW + (segW - fm.stringWidth(s)) / 2);
            g.drawString(s, x, (h - fm.getHeight()) / 2 + fm.getAscent());
        }
        if (isFocusOwner()) {
            g.setColor(Theme.alpha(Theme.ACCENT, 0.35));
            g.setStroke(new BasicStroke(2));
            g.drawRoundRect(1, 1, w - 3, h - 3, 18, 18);
        }
        g.dispose();
    }
}
