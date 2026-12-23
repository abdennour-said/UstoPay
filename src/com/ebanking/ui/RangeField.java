package com.ebanking.ui;

import com.ebanking.common.Format;
import com.ebanking.common.I18n;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;

/**
 * Montant choisi de deux façons, toujours synchronisées : en glissant le curseur sur une réglette
 * (pas de {@code step}) ou en tapant la valeur exacte dans le champ. Bornes affichées sous la réglette.
 */
public class RangeField extends JPanel {

    private final Field field;
    private final Track track;
    private final double min, max, step;
    private double value;
    private boolean syncing;

    public RangeField(String label, double min, double max, double step, double value) {
        super(Stack.vertical(8));
        setOpaque(false);
        this.min = min;
        this.max = max;
        this.step = step;
        this.value = clamp(value);
        field = new Field(label, "0").suffix("DA");
        field.setText(Format.number(this.value));
        track = new Track();

        JPanel bounds = new JPanel(new BorderLayout());
        bounds.setOpaque(false);
        bounds.add(UI.caption(Format.money(min)), BorderLayout.LINE_START);
        bounds.add(UI.caption(Format.money(max)), BorderLayout.LINE_END);

        add(field);
        add(track);
        add(bounds);

        // saisie → réglette (sans réécrire le texte pendant la frappe)
        field.onChange(() -> {
            if (syncing) return;
            double v = Format.parseAmount(field.text());
            if (!Double.isNaN(v)) { this.value = v; track.pos.setTarget(fraction(clamp(v))); }
        });
        // en quittant le champ, la valeur est ramenée dans les bornes
        field.input().addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) {
                double v = Format.parseAmount(field.text());
                if (!Double.isNaN(v)) setValue(v);
            }
        });
    }

    /** Valeur saisie (peut être hors bornes tant que le champ n'a pas été quitté : voir {@link #check()}). */
    public double value() {
        double v = Format.parseAmount(field.text());
        return Double.isNaN(v) ? Double.NaN : v;
    }

    /** Vérifie la valeur ; affiche l'erreur sous le champ et renvoie false si elle est invalide. */
    public boolean check() {
        double v = value();
        if (Double.isNaN(v) || v < min - 1e-9 || v > max + 1e-9) {
            field.setError(I18n.f("Entre {0} et {1}.", Format.money(min), Format.money(max)));
            field.focus();
            return false;
        }
        return true;
    }

    public void setValue(double v) {
        value = clamp(v);
        syncing = true;
        field.setText(Format.number(value));
        syncing = false;
        track.pos.setTarget(fraction(value));
    }

    public RangeField helper(String h) { field.helper(h); return this; }

    private double clamp(double v) { return Math.max(min, Math.min(max, v)); }
    private double fraction(double v) { return max <= min ? 0 : (v - min) / (max - min); }

    /** Réglette : rail, partie remplie et pastille que l'on fait glisser (flèches du clavier aussi). */
    private final class Track extends JComponent {
        final Spring pos = Spring.ui(fraction(value), this::repaint);
        final Spring press = Spring.ui(0, this::repaint);
        static final int THUMB = 22, H = 30;

        Track() {
            setPreferredSize(new Dimension(200, H));
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter m = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { requestFocusInWindow(); press.setTarget(1); drag(e.getX(), true); }
                @Override public void mouseDragged(MouseEvent e) { drag(e.getX(), true); }
                @Override public void mouseReleased(MouseEvent e) { press.setTarget(0); }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            addKeyListener(new KeyAdapter() {
                @Override public void keyPressed(KeyEvent e) {
                    int d = e.getKeyCode() == KeyEvent.VK_RIGHT || e.getKeyCode() == KeyEvent.VK_UP ? 1
                            : e.getKeyCode() == KeyEvent.VK_LEFT || e.getKeyCode() == KeyEvent.VK_DOWN ? -1 : 0;
                    if (d == 0) return;
                    if (I18n.rtl() && (e.getKeyCode() == KeyEvent.VK_RIGHT || e.getKeyCode() == KeyEvent.VK_LEFT)) d = -d;
                    setValue(snap(clamp(value) + d * step));
                }
            });
            addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { repaint(); }
                @Override public void focusLost(FocusEvent e) { repaint(); }
            });
        }

        private double snap(double v) { return clamp(Math.round(v / step) * step); }

        private void drag(int mx, boolean animate) {
            int left = THUMB / 2, w = getWidth() - THUMB;
            double f = w <= 0 ? 0 : (mx - left) / (double) w;
            if (I18n.rtl()) f = 1 - f;
            f = Math.max(0, Math.min(1, f));
            double v = snap(min + f * (max - min));
            value = v;
            syncing = true;
            field.setText(Format.number(v));
            field.setError(null);
            syncing = false;
            pos.snap(fraction(v));
            repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int left = THUMB / 2, w = getWidth() - THUMB, cy = getHeight() / 2, rail = 6;
            double f = Math.max(0, Math.min(1, pos.value));
            int tx = (int) Math.round(I18n.rtl() ? left + w * (1 - f) : left + w * f);
            g.setColor(Theme.FILL_STRONG);
            g.fillRoundRect(left, cy - rail / 2, w, rail, rail, rail);
            g.setColor(Theme.ACCENT);
            if (I18n.rtl()) g.fillRoundRect(tx, cy - rail / 2, left + w - tx, rail, rail, rail);
            else g.fillRoundRect(left, cy - rail / 2, tx - left, rail, rail, rail);
            int d = (int) Math.round(THUMB + 4 * press.value);
            if (isFocusOwner()) {
                g.setColor(Theme.alpha(Theme.ACCENT, 0.22));
                g.fillOval(tx - d / 2 - 4, cy - d / 2 - 4, d + 8, d + 8);
            }
            Theme.shadow(g, tx - d / 2, cy - d / 2 + 1, d, d, d, 4, 0.18);
            g.setColor(Color.WHITE);
            g.fillOval(tx - d / 2, cy - d / 2, d, d);
            g.setColor(Theme.ACCENT);
            g.setStroke(new BasicStroke(2.5f));
            g.drawOval(tx - d / 2 + 1, cy - d / 2 + 1, d - 2, d - 2);
            g.dispose();
        }
    }
}
