package com.ebanking.banker;

import com.ebanking.common.Format;
import com.ebanking.ui.Spring;
import com.ebanking.ui.Theme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Graphiques du tableau de bord, dessinés en Java2D.
 * Palette catégorielle validée (daltonisme) : bleu #257DE0 = entrées, orange #F47230 = sorties.
 * Les textes restent dans les couleurs de texte ; les valeurs exactes sont dans la légende et l'infobulle.
 */
final class Charts {
    private Charts() {}

    static final Color SERIES_1 = new Color(0x257DE0), SERIES_2 = new Color(0xF47230);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");

    /** Barre aux coins supérieurs arrondis (4 px), ancrée sur la ligne de base. */
    private static Shape bar(double x, double y, double w, double h) {
        double r = Math.min(4, Math.min(w / 2, h));
        Path2D.Double p = new Path2D.Double();
        p.moveTo(x, y + h);
        p.lineTo(x, y + r);
        p.quadTo(x, y, x + r, y);
        p.lineTo(x + w - r, y);
        p.quadTo(x + w, y, x + w, y + r);
        p.lineTo(x + w, y + h);
        p.closePath();
        return p;
    }

    /** Échelle « ronde » : 1, 2, 2.5, 5 × 10^n. */
    private static double niceMax(double v) {
        if (v <= 0) return 1;
        double e = Math.pow(10, Math.floor(Math.log10(v)));
        for (double m : new double[] {1, 2, 2.5, 5, 10}) if (m * e >= v) return m * e;
        return 10 * e;
    }

    private static String compact(double v) {
        if (v >= 1_000_000) return Format.number(v / 1_000_000).replace(",00", "") + " M";
        if (v >= 1_000) return Format.number(v / 1_000).replace(",00", "") + " k";
        return Format.number(v).replace(",00", "");
    }

    // ------------------------------------------------------------------ volume journalier (barres groupées)

    static class Volume extends JComponent {
        private final LocalDate[] days;
        private final double[] in, out;
        private final int[] ops;
        private final Spring grow = Spring.ui(0, this::repaint);
        private int hover = -1;

        Volume(LocalDate[] days, double[] in, double[] out, int[] ops) {
            this.days = days; this.in = in; this.out = out; this.ops = ops;
            setPreferredSize(new Dimension(600, 250));
            MouseAdapter m = new MouseAdapter() {
                @Override public void mouseMoved(MouseEvent e) { setHover(indexAt(e.getX())); }
                @Override public void mouseExited(MouseEvent e) { setHover(-1); }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            SwingUtilities.invokeLater(() -> grow.setTarget(1));
        }

        private static final int LEFT = 56, RIGHT = 8, TOP = 10, BOTTOM = 26;

        private int indexAt(int x) {
            double slot = (getWidth() - LEFT - RIGHT) / (double) days.length;
            int i = (int) Math.floor((x - LEFT) / slot);
            return i < 0 || i >= days.length ? -1 : i;
        }

        private void setHover(int i) { if (i != hover) { hover = i; repaint(); } }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int w = getWidth(), h = getHeight();
            int plotW = w - LEFT - RIGHT, plotH = h - TOP - BOTTOM;
            double max = 0;
            for (int i = 0; i < days.length; i++) max = Math.max(max, Math.max(in[i], out[i]));
            max = niceMax(max);

            // grille et axe des valeurs, discrets
            g.setFont(Theme.font(11, Theme.REGULAR));
            FontMetrics fm = g.getFontMetrics();
            for (int k = 0; k <= 4; k++) {
                int y = TOP + (int) Math.round(plotH * (1 - k / 4.0));
                g.setColor(k == 0 ? Theme.FILL_STRONG : Theme.SEPARATOR);
                g.fillRect(LEFT, y, plotW, 1);
                String t = compact(max * k / 4);
                g.setColor(Theme.TERTIARY);
                g.drawString(t, LEFT - 8 - fm.stringWidth(t), y + fm.getAscent() / 2 - 1);
            }

            double slot = plotW / (double) days.length;
            double barW = Math.max(3, Math.min(16, (slot - 8) / 2));
            int base = TOP + plotH;
            for (int i = 0; i < days.length; i++) {
                double cx = LEFT + slot * i + slot / 2;
                if (i == hover) {
                    g.setColor(Theme.alpha(Theme.OVERLAY, 0.05));
                    g.fillRoundRect((int) (LEFT + slot * i + 2), TOP, (int) slot - 4, plotH, 10, 10);
                }
                double hi = plotH * in[i] / max * grow.value, ho = plotH * out[i] / max * grow.value;
                g.setColor(SERIES_1);
                if (in[i] > 0) g.fill(bar(cx - barW - 1, base - hi, barW, hi)); // 2 px d'écart entre les barres
                g.setColor(SERIES_2);
                if (out[i] > 0) g.fill(bar(cx + 1, base - ho, barW, ho));
                if (i % 2 == (days.length - 1) % 2 || i == hover) {
                    String d = i == days.length - 1 ? com.ebanking.common.I18n.tr("Auj.") : days[i].format(DAY);
                    g.setColor(i == hover ? Theme.LABEL : Theme.TERTIARY);
                    g.drawString(d, (int) (cx - fm.stringWidth(d) / 2.0), h - 8);
                }
            }

            if (hover >= 0) tooltip(g, hover, LEFT + slot * hover + slot / 2);
            g.dispose();
        }

        private void tooltip(Graphics2D g, int i, double cx) {
            String title = days[i].format(Format.pattern("EEEE d MMMM"));
            String l1 = com.ebanking.common.I18n.tr("Entrées") + "  " + Format.money(in[i]);
            String l2 = com.ebanking.common.I18n.tr("Sorties") + "  " + Format.money(out[i]);
            String l3 = com.ebanking.common.I18n.f(ops[i] > 1 ? "{0} opérations" : "{0} opération", ops[i]);
            Font tf = Theme.font(12, Theme.SEMIBOLD), bf = Theme.font(12, Theme.REGULAR);
            FontMetrics a = g.getFontMetrics(tf), b = g.getFontMetrics(bf);
            int tw = Math.max(a.stringWidth(title), Math.max(b.stringWidth(l1), Math.max(b.stringWidth(l2), b.stringWidth(l3)))) + 34;
            int th = 84;
            int x = (int) Math.round(cx + 14);
            if (x + tw > getWidth() - 4) x = (int) Math.round(cx - 14 - tw);
            int y = TOP + 4;
            Theme.shadow(g, x, y, tw, th, 12, 6, 0.18);
            g.setColor(Theme.dark ? Theme.FILL : Color.WHITE);
            g.fillRoundRect(x, y, tw, th, 12, 12);
            g.setColor(Theme.HAIRLINE);
            g.drawRoundRect(x, y, tw - 1, th - 1, 12, 12);
            g.setFont(tf);
            g.setColor(Theme.LABEL);
            g.drawString(title, x + 12, y + 20);
            g.setFont(bf);
            swatchLine(g, SERIES_1, l1, x + 12, y + 40);
            swatchLine(g, SERIES_2, l2, x + 12, y + 58);
            g.setColor(Theme.SECONDARY);
            g.drawString(l3, x + 12, y + 76);
        }

        private static void swatchLine(Graphics2D g, Color c, String s, int x, int y) {
            g.setColor(c);
            g.fillRoundRect(x, y - 9, 10, 10, 3, 3);
            g.setColor(Theme.LABEL);
            g.drawString(s, x + 16, y);
        }
    }

    /** Légende : pastille de couleur + nom + total (le nom et le total restent en couleur de texte). */
    static JComponent legend(String[] names, Color[] colors, String[] totals) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEADING, 18, 0));
        p.setOpaque(false);
        for (int i = 0; i < names.length; i++) {
            Color c = colors[i];
            JLabel l = new JLabel("<html>" + com.ebanking.common.I18n.tr(names[i]) + " <b>" + totals[i] + "</b></html>");
            l.setFont(Theme.font(13, Theme.REGULAR));
            l.setForeground(Theme.LABEL);
            l.setIcon(new Icon() {
                public void paintIcon(Component cc, Graphics g0, int x, int y) {
                    Graphics2D g = Theme.hq(g0);
                    g.setColor(c);
                    g.fillRoundRect(x, y + 1, 10, 10, 3, 3);
                    g.dispose();
                }
                public int getIconWidth() { return 10; }
                public int getIconHeight() { return 12; }
            });
            l.setIconTextGap(7);
            p.add(l);
        }
        return p;
    }

    // ------------------------------------------------------------------ classement horizontal (une série)

    static class Ranking extends JComponent {
        private final List<String> names;
        private final List<String> subs;
        private final List<Double> values;
        private final Spring grow = Spring.ui(0, this::repaint);
        private int hover = -1;
        private static final int ROW = 44;

        Ranking(List<String> names, List<String> subs, List<Double> values) {
            this.names = names; this.subs = subs; this.values = values;
            setPreferredSize(new Dimension(300, Math.max(1, names.size()) * ROW));
            MouseAdapter m = new MouseAdapter() {
                @Override public void mouseMoved(MouseEvent e) { int i = e.getY() / ROW; set(i < names.size() ? i : -1); }
                @Override public void mouseExited(MouseEvent e) { set(-1); }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            SwingUtilities.invokeLater(() -> grow.setTarget(1));
        }

        private void set(int i) {
            if (i == hover) return;
            hover = i;
            setToolTipText(i < 0 ? null : names.get(i) + " · " + subs.get(i) + " · " + Format.money(values.get(i)));
            repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int w = getWidth();
            double max = 0;
            for (double v : values) max = Math.max(max, v);
            if (max <= 0) max = 1;
            g.setFont(Theme.font(13, Theme.MEDIUM));
            FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i < names.size(); i++) {
                int y = i * ROW;
                if (i == hover) { g.setColor(Theme.alpha(Theme.OVERLAY, 0.04)); g.fillRoundRect(-6, y + 1, w + 12, ROW - 2, 10, 10); }
                String value = Format.money(values.get(i));
                g.setFont(Theme.font(13, Theme.MEDIUM));
                g.setColor(Theme.LABEL);
                int nw = g.getFontMetrics().stringWidth(names.get(i));
                g.drawString(names.get(i), com.ebanking.ui.Settings.x(0, nw, w), y + 16);
                g.setFont(Theme.font(13, Theme.SEMIBOLD));
                int vw = g.getFontMetrics().stringWidth(value);
                g.drawString(value, com.ebanking.ui.Settings.x(w - vw, vw, w), y + 16);
                double bw = (w) * Math.max(0, values.get(i)) / max * grow.value;
                g.setColor(Theme.FILL);
                g.fillRoundRect(0, y + 24, w, 8, 8, 8);
                g.setColor(SERIES_1);
                int bl = (int) Math.max(8, bw);
                if (bw > 0) g.fillRoundRect(com.ebanking.ui.Settings.x(0, bl, w), y + 24, bl, 8, 8, 8);
            }
            g.dispose();
        }
    }
}
