package com.ebanking.ui;

import com.ebanking.common.I18n;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;

/** Interrupteur marche / arrêt animé (style iOS). Le bouton suit le sens de lecture en arabe. */
public class Switch extends JComponent {
    private boolean on;
    private final Spring knob;
    private Consumer<Boolean> onChange = v -> { };

    public Switch(boolean on) {
        this.on = on;
        knob = Spring.ui(on ? 1 : 0, this::repaint);
        setPreferredSize(new Dimension(46, 28));
        setMaximumSize(new Dimension(46, 28));
        setFocusable(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { if (isEnabled()) { requestFocusInWindow(); toggle(); } }
        });
        addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if (isEnabled() && (e.getKeyCode() == KeyEvent.VK_SPACE || e.getKeyCode() == KeyEvent.VK_ENTER)) toggle();
            }
        });
    }

    public boolean isOn() { return on; }

    public void setOn(boolean v) { on = v; knob.setTarget(v ? 1 : 0); }

    public Switch onChange(Consumer<Boolean> c) { onChange = c; return this; }

    private void toggle() { setOn(!on); onChange.accept(on); }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = Theme.hq(g0);
        int w = 46, h = 28, y = (getHeight() - h) / 2;
        double p = Math.max(0, Math.min(1, knob.value));
        if (!isEnabled()) g.setComposite(AlphaComposite.SrcOver.derive(0.45f));
        g.setColor(Theme.mix(Theme.FILL_STRONG, Theme.GREEN, p));
        g.fillRoundRect(0, y, w, h, h, h);
        double t = I18n.rtl() ? 1 - p : p;
        int d = h - 4, x = (int) Math.round(2 + t * (w - d - 4));
        g.setColor(new Color(0, 0, 0, 40));
        g.fillOval(x, y + 3, d, d);
        g.setColor(Color.WHITE);
        g.fillOval(x, y + 2, d, d);
        if (isFocusOwner()) {
            g.setColor(Theme.alpha(Theme.ACCENT, 0.45));
            g.setStroke(new BasicStroke(2f));
            g.drawRoundRect(1, y + 1, w - 2, h - 2, h, h);
        }
        g.dispose();
    }
}
