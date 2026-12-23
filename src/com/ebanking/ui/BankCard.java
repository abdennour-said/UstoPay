package com.ebanking.ui;

import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Carte bancaire UstoPay dessinée en Java2D, au format ISO 7810 (85,6 × 54 mm).
 * Quatre gammes : Classic, Gold, Platinum et Black. Tout est proportionnel à la largeur.
 */
public final class BankCard {
    private BankCard() {}

    public enum Tier {
        CLASSIC("CLASSIC", "4970  1182  5530  1024",
                new Color[] {new Color(46, 128, 240), new Color(22, 78, 196), new Color(12, 42, 130)},
                new Color(226, 232, 242), new Color(150, 162, 182), Color.WHITE),
        GOLD("GOLD", "5172  6604  2381  7719",
                new Color[] {new Color(246, 222, 160), new Color(214, 174, 96), new Color(156, 112, 48)},
                new Color(70, 46, 12), new Color(110, 78, 30), new Color(52, 34, 8)),
        PLATINUM("PLATINUM", "5281  0473  9216  4242",
                new Color[] {new Color(24, 36, 72), new Color(12, 20, 44), new Color(6, 10, 26)},
                new Color(226, 192, 120), new Color(160, 124, 62), new Color(240, 243, 250)),
        BLACK("BLACK", "5390  2275  6648  0311",
                new Color[] {new Color(46, 46, 50), new Color(22, 22, 25), new Color(8, 8, 10)},
                new Color(208, 210, 216), new Color(120, 122, 130), new Color(236, 236, 240));

        public final String label, number;
        final Color[] bg;
        final Color accent, accentDark, ink;

        Tier(String label, String number, Color[] bg, Color accent, Color accentDark, Color ink) {
            this.label = label; this.number = number; this.bg = bg;
            this.accent = accent; this.accentDark = accentDark; this.ink = ink;
        }

        boolean light() { return this == GOLD; }
    }

    public static int height(int width) { return Math.round(width / 1.586f); }

    /** Dessine la carte de présentation de la gamme (sans numéro ni titulaire), ombre comprise. */
    public static void paint(Graphics2D g, Tier t, int x, int y, int w, int h) {
        paint(g, t, x, y, w, h, null, null, null);
    }

    /** Dessine une carte avec ses propres informations (numéro masqué, titulaire, date d'expiration). */
    public static void paint(Graphics2D g, Tier t, int x, int y, int w, int h, String number, String holder, String expiry) {
        Graphics2D c = (Graphics2D) g.create();
        c.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        c.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        c.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        c.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        float u = w / 380f; // unité de mesure
        int r = Math.round(w * 0.055f);
        background(c, t, x, y, w, h, u, r);

        int pad = Math.round(26 * u);

        // logo, nom et gamme
        Brand.paint(c, x + pad, y + Math.round(20 * u), Math.round(34 * u));
        c.setColor(t.ink);
        c.setFont(Theme.font(17 * u, Theme.BOLD));
        c.drawString(Brand.NAME, x + pad + Math.round(42 * u), y + Math.round(43 * u));
        boolean demo = holder == null;
        if (!demo) {
            c.setFont(Theme.font(9 * u, Theme.SEMIBOLD));
            c.setColor(t.accent);
            c.drawString(t.label, x + w - pad - c.getFontMetrics().stringWidth(t.label), y + Math.round(42 * u));
        }

        // puce EMV
        int chipX = x + pad + Math.round(4 * u), chipY = y + Math.round(78 * u);
        int chipW = Math.round(46 * u), chipH = Math.round(35 * u);
        boolean silverChip = t == Tier.BLACK || t == Tier.CLASSIC;
        Color[] chip = silverChip
                ? new Color[] {new Color(236, 238, 242), new Color(176, 180, 190), new Color(222, 225, 232)}
                : new Color[] {new Color(244, 222, 160), new Color(206, 168, 92), new Color(236, 206, 138)};
        c.setPaint(new LinearGradientPaint(chipX, chipY, chipX + chipW, chipY + chipH, new float[] {0f, 0.5f, 1f}, chip));
        c.fillRoundRect(chipX, chipY, chipW, chipH, Math.round(9 * u), Math.round(9 * u));
        c.setColor(silverChip ? new Color(90, 94, 104, 170) : new Color(130, 96, 40, 170));
        c.setStroke(new BasicStroke(Math.max(1f, 1.1f * u)));
        int midY = chipY + chipH / 2, third = chipW / 3;
        c.drawLine(chipX, midY, chipX + third, midY);
        c.drawLine(chipX + 2 * third, midY, chipX + chipW, midY);
        c.drawLine(chipX, chipY + chipH / 4, chipX + chipW, chipY + chipH / 4);
        c.drawLine(chipX, chipY + chipH * 3 / 4, chipX + chipW, chipY + chipH * 3 / 4);
        c.drawRoundRect(chipX + third, chipY + chipH / 4, third, chipH / 2, Math.round(4 * u), Math.round(4 * u));

        // sans contact
        int wx = chipX + chipW + Math.round(14 * u), wy = chipY + chipH / 2;
        c.setColor(withAlpha(t.ink, 200));
        c.setStroke(new BasicStroke(1.8f * u, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = 0; i < 4; i++) {
            float rr = (5 + i * 5) * u;
            c.draw(new Arc2D.Float(wx - rr, wy - rr, 2 * rr, 2 * rr, -40, 80, Arc2D.OPEN));
        }

        // numéro (en relief) : seulement les 4 derniers chiffres d'une vraie carte
        int by = y + h - Math.round(24 * u);
        if (number != null && !number.isEmpty()) {
            c.setFont(Theme.font(19 * u, Theme.MEDIUM));
            int ny = y + Math.round(150 * u);
            c.setColor(t.light() ? new Color(255, 255, 255, 120) : new Color(0, 0, 0, 90));
            c.drawString(number, x + pad + 1, ny + 1);
            c.setColor(t.ink);
            c.drawString(number, x + pad, ny);
        }
        if (demo) {
            // carte de présentation : le nom de la gamme en grand, en bas à gauche
            c.setFont(Theme.font(22 * u, Theme.BOLD));
            c.setColor(t.light() ? new Color(255, 255, 255, 110) : new Color(0, 0, 0, 80));
            c.drawString(t.label, x + pad + 1, by + 1);
            c.setColor(t.accent);
            c.drawString(t.label, x + pad, by);
        } else {
        // titulaire et validité
        c.setFont(Theme.font(7.5f * u, Theme.SEMIBOLD));
        c.setColor(withAlpha(t.ink, 150));
        c.drawString("CARD HOLDER", x + pad, by - Math.round(16 * u));
        int vx = x + Math.round(w * 0.52f);
        c.drawString("VALID THRU", vx, by - Math.round(16 * u));
        c.setFont(Theme.font(12 * u, Theme.SEMIBOLD));
        c.setColor(t.ink);
        c.drawString(fit(c, holder.toUpperCase(), Math.round(w * 0.52f) - pad - Math.round(8 * u)), x + pad, by);
        c.drawString(expiry, vx, by);
        }

        // pastille réseau (marque propre à l'application)
        c.setFont(Theme.font(10 * u, Theme.BOLD));
        String net = t == Tier.CLASSIC ? "DEBIT" : "CREDIT";
        int nw = c.getFontMetrics().stringWidth(net) + Math.round(16 * u), nh = Math.round(20 * u);
        int nx = x + w - pad - nw, nyb = by - nh + Math.round(4 * u);
        Color badge = t.light() ? t.accent : t.accent;
        c.setColor(withAlpha(badge, 40));
        c.fillRoundRect(nx, nyb, nw, nh, nh, nh);
        c.setColor(badge);
        c.setStroke(new BasicStroke(1f));
        c.drawRoundRect(nx, nyb, nw, nh, nh, nh);
        c.drawString(net, nx + Math.round(8 * u), nyb + nh - Math.round(6 * u));
        c.dispose();
    }

    /** Fond commun aux deux faces : ombre, dégradé de la gamme, guillochis, reflet, liseré et bord. */
    private static void background(Graphics2D c, Tier t, int x, int y, int w, int h, float u, int r) {
        RoundRectangle2D shape = new RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2);
        Theme.shadow(c, x, y + Math.round(6 * u), w, h, r * 2, Math.round(22 * u), 0.45);
        c.setPaint(new LinearGradientPaint(x, y, x + w, y + h, new float[] {0f, 0.55f, 1f}, t.bg));
        c.fill(shape);

        Shape old = c.getClip();
        c.clip(shape);
        // guillochis : cercles concentriques très fins
        c.setStroke(new BasicStroke(Math.max(0.6f, u)));
        Color line = t.light() ? new Color(255, 255, 255, 26) : new Color(255, 255, 255, 8);
        for (int i = 0; i < 14; i++) {
            c.setColor(line);
            float o = i * 16 * u;
            c.draw(new Ellipse2D.Float(x + w * 0.55f - o, y - h * 0.9f - o, w * 0.9f + 2 * o, w * 0.9f + 2 * o));
        }
        // reflet métallique
        c.setPaint(new GradientPaint(x, y, new Color(255, 255, 255, t.light() ? 70 : 34),
                x + w * 0.6f, y + h * 0.6f, new Color(255, 255, 255, 0)));
        c.fill(new Rectangle2D.Float(x, y, w, h));
        // liseré en bas
        c.setPaint(new GradientPaint(x, 0, t.accentDark, x + w, 0, t.accent));
        c.fillRect(x, y + h - Math.round(5 * u), w, Math.round(5 * u));
        c.setClip(old);
        c.setColor(new Color(255, 255, 255, t.light() ? 110 : 40));
        c.setStroke(new BasicStroke(1f));
        c.draw(new RoundRectangle2D.Float(x + 0.5f, y + 0.5f, w - 1, h - 1, r * 2, r * 2));

    }

    /**
     * Dos de la carte, affiché après le mot de passe : numéro complet, date de validité, CVV et titulaire
     * (comme les cartes virtuelles des applications mobiles, où l'on retourne la carte pour voir ses données).
     */
    public static void paintBack(Graphics2D g, Tier t, int x, int y, int w, int h,
                                 String number, String validThru, String cvv, String holder) {
        Graphics2D c = (Graphics2D) g.create();
        c.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        c.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        c.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        float u = w / 380f;
        int r = Math.round(w * 0.055f);
        background(c, t, x, y, w, h, u, r);
        int pad = Math.round(26 * u);
        // piste magnétique
        Shape old = c.getClip();
        c.clip(new RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2));
        c.setColor(new Color(8, 8, 10, 215));
        c.fillRect(x, y + Math.round(22 * u), w, Math.round(34 * u));
        c.setClip(old);

        Color soft = withAlpha(t.ink, 150);
        c.setFont(Theme.font(8 * u, Theme.SEMIBOLD));
        c.setColor(soft);
        c.drawString("CARD NUMBER", x + pad, y + Math.round(86 * u));
        c.setFont(Theme.font(22 * u, Theme.MEDIUM));
        c.setColor(t.ink);
        c.drawString(number == null ? "" : number, x + pad, y + Math.round(114 * u));

        int row = y + Math.round(150 * u), val = y + Math.round(172 * u), col2 = x + pad + Math.round(118 * u);
        c.setFont(Theme.font(8 * u, Theme.SEMIBOLD));
        c.setColor(soft);
        c.drawString("VALID THRU", x + pad, row);
        c.drawString("CVV", col2, row);
        c.setFont(Theme.font(15 * u, Theme.SEMIBOLD));
        c.setColor(t.ink);
        c.drawString(validThru == null ? "" : validThru, x + pad, val);
        // le CVV dans une petite case claire, comme au dos des vraies cartes
        c.setFont(Theme.font(15 * u, Theme.BOLD));
        String v = cvv == null ? "" : cvv;
        int bw = c.getFontMetrics().stringWidth(v) + Math.round(16 * u), bh = Math.round(24 * u);
        c.setColor(new Color(248, 248, 250, 235));
        c.fillRoundRect(col2 - Math.round(4 * u), val - bh + Math.round(6 * u), bw, bh, Math.round(8 * u), Math.round(8 * u));
        c.setColor(new Color(20, 22, 30));
        c.drawString(v, col2 + Math.round(4 * u), val);

        int by = y + h - Math.round(24 * u);
        c.setFont(Theme.font(12 * u, Theme.SEMIBOLD));
        c.setColor(t.ink);
        c.drawString(fit(c, holder == null ? "" : holder.toUpperCase(), Math.round(w * 0.6f)), x + pad, by);
        Brand.paint(c, x + w - pad - Math.round(30 * u), by - Math.round(24 * u), Math.round(30 * u));
        c.dispose();
    }

    private static String fit(Graphics2D g, String s, int max) {
        FontMetrics fm = g.getFontMetrics();
        if (fm.stringWidth(s) <= max) return s;
        while (s.length() > 1 && fm.stringWidth(s + "…") > max) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    /** Gamme graphique correspondant à une gamme de carte du serveur. */
    public static Tier of(com.ebanking.common.Card.Tier t) { return Tier.valueOf(t.name()); }

    private static Color withAlpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }
}
