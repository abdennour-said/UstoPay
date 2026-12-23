package com.ebanking.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;

/** Icônes vectorielles dessinées en Java2D (grille 20×20, trait arrondi) : nettes à toutes les échelles. */
public enum Icons {
    HOME, LIST, UPDOWN, TRANSFER, CURRENCY, CREDIT, CHAT, PERSON, LOGOUT, USERS, CHECK, ALERT,
    BANK, COPY, DOWNLOAD, SEND, SEARCH, IN, OUT, PLUS, MINUS, LOCK, PERCENT, SERVER, CLOSE,
    CALENDAR, WALLET, CHART, BELL, TRASH, STAR, REPEAT, SUN, MOON, GLOBE, GEAR, SPARKLE, EYE, EYE_OFF, CART, MIZAN;

    public void paint(Graphics2D g0, double x, double y, double size, Color color) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.translate(x, y);
        g.scale(size / 20.0, size / 20.0);
        g.setColor(color);
        g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (this) {
            case HOME:
                g.draw(path(3, 9.5, 10, 3.5, 17, 9.5));
                g.draw(new RoundRectangle2D.Double(5, 8.5, 10, 8.5, 2.5, 2.5));
                g.draw(line(10, 13, 10, 17));
                break;
            case LIST:
                for (int i = 0; i < 3; i++) {
                    g.fill(new Ellipse2D.Double(3.2, 4.2 + i * 5.3, 2.2, 2.2));
                    g.draw(line(8, 5.3 + i * 5.3, 17, 5.3 + i * 5.3));
                }
                break;
            case UPDOWN:
                g.draw(line(6.5, 16.5, 6.5, 3.5)); g.draw(path(3.5, 6.5, 6.5, 3.5, 9.5, 6.5));
                g.draw(line(13.5, 3.5, 13.5, 16.5)); g.draw(path(10.5, 13.5, 13.5, 16.5, 16.5, 13.5));
                break;
            case TRANSFER:
                g.draw(line(3.5, 7, 16.5, 7)); g.draw(path(13.5, 4, 16.5, 7, 13.5, 10));
                g.draw(line(16.5, 13, 3.5, 13)); g.draw(path(6.5, 10, 3.5, 13, 6.5, 16));
                break;
            case CURRENCY:
                g.draw(new Ellipse2D.Double(2.5, 2.5, 15, 15));
                g.draw(new Arc2D.Double(6.2, 6, 8.4, 8, 50, 260, Arc2D.OPEN));
                g.draw(line(5.5, 9, 11, 9)); g.draw(line(5.5, 11.2, 11, 11.2));
                break;
            case CREDIT:
                g.draw(new RoundRectangle2D.Double(2.5, 4.5, 15, 11, 3, 3));
                g.draw(line(2.5, 8.2, 17.5, 8.2));
                g.draw(line(5.5, 12.5, 8.5, 12.5));
                break;
            case CHAT:
                g.draw(new RoundRectangle2D.Double(2.5, 3.5, 15, 10.5, 5, 5));
                g.draw(path(6.5, 14, 5.5, 17, 9.5, 14));
                break;
            case PERSON:
                g.draw(new Ellipse2D.Double(7, 3, 6, 6));
                g.draw(new Arc2D.Double(3.5, 11, 13, 11, 0, 180, Arc2D.OPEN));
                break;
            case USERS:
                g.draw(new Ellipse2D.Double(4, 4, 5, 5));
                g.draw(new Arc2D.Double(1.5, 11, 10, 9, 0, 180, Arc2D.OPEN));
                g.draw(new Arc2D.Double(11, 3.5, 5, 5, -60, 280, Arc2D.OPEN));
                g.draw(new Arc2D.Double(11.5, 10.5, 7, 8, 0, 120, Arc2D.OPEN));
                break;
            case LOGOUT:
                g.draw(path(9, 3.5, 4, 3.5, 4, 16.5, 9, 16.5));
                g.draw(line(8.5, 10, 17, 10)); g.draw(path(14, 7, 17, 10, 14, 13));
                break;
            case CHECK:
                g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(path(4.5, 10.5, 8.5, 14.5, 15.5, 5.5));
                break;
            case ALERT:
                g.draw(new Ellipse2D.Double(2.5, 2.5, 15, 15));
                g.draw(line(10, 6, 10, 11));
                g.fill(new Ellipse2D.Double(9, 13, 2, 2));
                break;
            case BANK:
                g.draw(path(2.5, 7.5, 10, 3, 17.5, 7.5, 2.5, 7.5));
                for (int i = 0; i < 4; i++) g.draw(line(4.5 + i * 3.7, 9.5, 4.5 + i * 3.7, 14.5));
                g.draw(line(2.5, 17, 17.5, 17));
                break;
            case COPY:
                g.draw(new RoundRectangle2D.Double(7, 7, 10, 10, 3, 3));
                g.draw(path(13, 4.5, 13, 3, 3, 3, 3, 13, 4.5, 13));
                break;
            case DOWNLOAD:
                g.draw(line(10, 3, 10, 12.5)); g.draw(path(6, 8.5, 10, 12.5, 14, 8.5));
                g.draw(path(3.5, 13, 3.5, 17, 16.5, 17, 16.5, 13));
                break;
            case SEND:
                g.draw(line(10, 16, 10, 4.5)); g.draw(path(5, 9.5, 10, 4.5, 15, 9.5));
                break;
            case SEARCH:
                g.draw(new Ellipse2D.Double(3, 3, 10, 10));
                g.draw(line(11.5, 11.5, 17, 17));
                break;
            case IN:
                g.draw(line(15, 5, 5.5, 14.5)); g.draw(path(5.5, 7.5, 5.5, 14.5, 12.5, 14.5));
                break;
            case OUT:
                g.draw(line(5, 15, 14.5, 5.5)); g.draw(path(7.5, 5.5, 14.5, 5.5, 14.5, 12.5));
                break;
            case PLUS:
                g.draw(line(10, 4, 10, 16)); g.draw(line(4, 10, 16, 10));
                break;
            case MINUS:
                g.draw(line(4, 10, 16, 10));
                break;
            case LOCK:
                g.draw(new RoundRectangle2D.Double(4, 9, 12, 8.5, 3, 3));
                g.draw(new Arc2D.Double(6.5, 3, 7, 8, 0, 180, Arc2D.OPEN));
                g.draw(line(6.5, 7, 6.5, 9)); g.draw(line(13.5, 7, 13.5, 9));
                break;
            case PERCENT:
                g.draw(line(15.5, 4.5, 4.5, 15.5));
                g.draw(new Ellipse2D.Double(3.5, 3.5, 4, 4));
                g.draw(new Ellipse2D.Double(12.5, 12.5, 4, 4));
                break;
            case SERVER:
                g.draw(new RoundRectangle2D.Double(3, 3.5, 14, 5.5, 2.5, 2.5));
                g.draw(new RoundRectangle2D.Double(3, 11, 14, 5.5, 2.5, 2.5));
                g.fill(new Ellipse2D.Double(5.5, 5.4, 1.8, 1.8));
                g.fill(new Ellipse2D.Double(5.5, 12.9, 1.8, 1.8));
                break;
            case CLOSE:
                g.draw(line(5, 5, 15, 15)); g.draw(line(15, 5, 5, 15));
                break;
            case CALENDAR:
                g.draw(new RoundRectangle2D.Double(3, 4.5, 14, 12.5, 3, 3));
                g.draw(line(3, 8.5, 17, 8.5));
                g.draw(line(7, 2.8, 7, 6)); g.draw(line(13, 2.8, 13, 6));
                g.fill(new Ellipse2D.Double(6, 11, 2, 2)); g.fill(new Ellipse2D.Double(9, 11, 2, 2));
                g.fill(new Ellipse2D.Double(12, 11, 2, 2));
                break;
            case WALLET:
                g.draw(new RoundRectangle2D.Double(2.5, 5, 15, 11.5, 3, 3));
                g.draw(path(4, 5, 13.5, 2.8, 14.5, 5));
                g.draw(new RoundRectangle2D.Double(12, 9, 5.5, 4, 2, 2));
                break;
            case CHART:
                g.draw(line(3, 17, 17, 17));
                g.draw(line(5.5, 17, 5.5, 11)); g.draw(line(10, 17, 10, 5)); g.draw(line(14.5, 17, 14.5, 8.5));
                break;
            case BELL:
                g.draw(path(4, 14, 5.5, 12, 5.5, 8.5));
                g.draw(new Arc2D.Double(5.5, 3.5, 9, 10, 0, 180, Arc2D.OPEN));
                g.draw(path(14.5, 8.5, 14.5, 12, 16, 14, 4, 14));
                g.draw(new Arc2D.Double(8, 14.5, 4, 3, 180, 180, Arc2D.OPEN));
                break;
            case TRASH:
                g.draw(line(3.5, 5.5, 16.5, 5.5));
                g.draw(path(8, 5.5, 8, 3.5, 12, 3.5, 12, 5.5));
                g.draw(path(5, 5.5, 6, 17, 14, 17, 15, 5.5));
                g.draw(line(8.5, 8.5, 8.7, 14)); g.draw(line(11.5, 8.5, 11.3, 14));
                break;
            case STAR: {
                Path2D.Double st = new Path2D.Double();
                for (int i = 0; i < 10; i++) {
                    double ang = -Math.PI / 2 + i * Math.PI / 5, rr = i % 2 == 0 ? 7.5 : 3.2;
                    double px = 10 + rr * Math.cos(ang), py = 10.6 + rr * Math.sin(ang);
                    if (i == 0) st.moveTo(px, py); else st.lineTo(px, py);
                }
                st.closePath();
                g.draw(st);
                break;
            }
            case SPARKLE: { // assistant IA : une grande étoile à quatre branches et une petite
                g.draw(sparkle(8.5, 11, 6.5));
                g.draw(sparkle(15.5, 5, 2.8));
                break;
            }
            case MIZAN: { // Mizan (« la balance ») : une balance dans une bulle de discussion
                Path2D bubble = new Path2D.Double();
                bubble.append(new Arc2D.Double(2.3, 1.7, 15.4, 15.4, 252, 336, Arc2D.OPEN), false);
                bubble.lineTo(2.6, 18.2);
                bubble.closePath();
                g.draw(bubble);
                g.setStroke(new BasicStroke(1.25f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(line(10, 5.2, 10, 12.6));                       // fléau vertical
                g.draw(line(5.9, 6.9, 14.1, 6.9));                     // bras
                g.draw(line(7.7, 12.8, 12.3, 12.8));                   // socle
                g.draw(path(5.9, 6.9, 4.7, 9.7, 7.1, 9.7, 5.9, 6.9));  // plateau gauche (cordes)
                g.draw(path(14.1, 6.9, 12.9, 9.7, 15.3, 9.7, 14.1, 6.9));
                g.fill(new Arc2D.Double(4.5, 8.6, 2.8, 2.4, 180, 180, Arc2D.CHORD));   // coupelles
                g.fill(new Arc2D.Double(12.7, 8.6, 2.8, 2.4, 180, 180, Arc2D.CHORD));
                break;
            }
            case EYE:
            case EYE_OFF: {
                Path2D eye = new Path2D.Double();
                eye.moveTo(2.5, 10);
                eye.quadTo(10, 2.2, 17.5, 10);
                eye.quadTo(10, 17.8, 2.5, 10);
                eye.closePath();
                g.draw(eye);
                g.draw(new Ellipse2D.Double(7.4, 7.4, 5.2, 5.2));
                if (this == EYE_OFF) g.draw(line(4, 3.5, 16, 16.5));
                break;
            }
            case CART:
                g.draw(path(2.5, 3.5, 5, 3.5, 7, 13, 15.5, 13, 17, 6.5, 5.8, 6.5));
                g.fill(new Ellipse2D.Double(7, 14.8, 2.4, 2.4));
                g.fill(new Ellipse2D.Double(13.4, 14.8, 2.4, 2.4));
                break;
            case REPEAT:
                g.draw(new Arc2D.Double(3.5, 4, 13, 12, 20, 250, Arc2D.OPEN));
                g.draw(path(16.5, 4.5, 16.2, 8.2, 12.6, 7.6));
                break;
            case SUN:
                g.draw(new Ellipse2D.Double(6.5, 6.5, 7, 7));
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i, c = Math.cos(a), s = Math.sin(a);
                    g.draw(line(10 + c * 5.6, 10 + s * 5.6, 10 + c * 7.6, 10 + s * 7.6));
                }
                break;
            case MOON: {
                Area moon = new Area(new Ellipse2D.Double(3, 3, 14, 14));
                moon.subtract(new Area(new Ellipse2D.Double(7.5, 0.5, 12, 12)));
                g.draw(moon);
                break;
            }
            case GLOBE:
                g.draw(new Ellipse2D.Double(2.5, 2.5, 15, 15));
                g.draw(new Ellipse2D.Double(6.5, 2.5, 7, 15));
                g.draw(line(2.5, 10, 17.5, 10));
                break;
            case GEAR: {
                g.draw(new Ellipse2D.Double(7.3, 7.3, 5.4, 5.4));
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i, c = Math.cos(a), s = Math.sin(a);
                    g.draw(line(10 + c * 5.2, 10 + s * 5.2, 10 + c * 7.4, 10 + s * 7.4));
                }
                g.draw(new Ellipse2D.Double(4.8, 4.8, 10.4, 10.4));
                break;
            }
        }
        g.dispose();
    }

    private static Line2D line(double a, double b, double c, double d) { return new Line2D.Double(a, b, c, d); }

    private static Path2D path(double... p) {
        Path2D.Double s = new Path2D.Double();
        s.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) s.lineTo(p[i], p[i + 1]);
        return s;
    }

    /** Icône Swing (pour JLabel, etc.). */
    public Icon icon(int size, Color color) {
        Icons self = this;
        return new Icon() {
            public void paintIcon(Component c, Graphics g, int x, int y) { self.paint((Graphics2D) g, x, y, size, color); }
            public int getIconWidth() { return size; }
            public int getIconHeight() { return size; }
        };
    }

    private static Shape sparkle(double cx, double cy, double r) {
        Path2D.Double p = new Path2D.Double();
        double k = r * 0.28;
        p.moveTo(cx, cy - r);
        p.quadTo(cx + k, cy - k, cx + r, cy);
        p.quadTo(cx + k, cy + k, cx, cy + r);
        p.quadTo(cx - k, cy + k, cx - r, cy);
        p.quadTo(cx - k, cy - k, cx, cy - r);
        p.closePath();
        return p;
    }
}
