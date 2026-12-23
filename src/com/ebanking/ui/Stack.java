package com.ebanking.ui;

import javax.swing.*;
import java.awt.*;

/**
 * Gestionnaires de disposition simples et prévisibles.
 *  - vertical : chaque enfant prend toute la largeur, à sa hauteur préférée ;
 *  - horizontal : enfants à leur largeur préférée, ceux marqués "flex" se partagent le reste ;
 *  - colonnes : n colonnes de même largeur.
 */
public final class Stack implements LayoutManager {

    public static final String FLEX = "stack.flex";

    private final boolean vertical;
    private final int gap;
    private final int columns; // > 0 : grille de colonnes égales

    private Stack(boolean vertical, int gap, int columns) {
        this.vertical = vertical;
        this.gap = gap;
        this.columns = columns;
    }

    public static JPanel v(int gap, Component... children) { return panel(new Stack(true, gap, 0), children); }
    public static JPanel h(int gap, Component... children) { return panel(new Stack(false, gap, 0), children); }
    public static JPanel cols(int n, int gap, Component... children) { return panel(new Stack(false, gap, n), children); }

    public static LayoutManager vertical(int gap) { return new Stack(true, gap, 0); }
    public static LayoutManager horizontal(int gap) { return new Stack(false, gap, 0); }

    private static JPanel panel(LayoutManager lm, Component... children) {
        JPanel p = new JPanel(lm);
        p.setOpaque(false);
        for (Component c : children) p.add(c);
        return p;
    }

    /** Marque un composant comme extensible dans une pile horizontale. */
    public static <T extends JComponent> T flex(T c) { c.putClientProperty(FLEX, Boolean.TRUE); return c; }

    /** Espace extensible. */
    public static JComponent spacer() {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setPreferredSize(new Dimension(0, 0));
        return flex(p);
    }

    /** Espace fixe. */
    public static JComponent gap(int size) {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setPreferredSize(new Dimension(size, size));
        return p;
    }

    private static boolean isFlex(Component c) {
        return c instanceof JComponent && Boolean.TRUE.equals(((JComponent) c).getClientProperty(FLEX));
    }

    @Override public void addLayoutComponent(String name, Component comp) { }
    @Override public void removeLayoutComponent(Component comp) { }

    @Override
    public Dimension minimumLayoutSize(Container parent) {
        Dimension d = preferredLayoutSize(parent);
        return vertical ? new Dimension(0, d.height) : new Dimension(0, d.height);
    }

    @Override
    public Dimension preferredLayoutSize(Container parent) {
        Insets in = parent.getInsets();
        int w = 0, h = 0, n = 0;
        int innerW = parent.getWidth() - in.left - in.right;
        if (columns > 0) {
            int count = parent.getComponentCount();
            int colW = innerW > 0 ? (innerW - gap * (columns - 1)) / columns : 0;
            int rows = (count + columns - 1) / columns;
            int maxW = 0;
            for (int r = 0; r < rows; r++) {
                int rowH = 0;
                for (int c = 0; c < columns && r * columns + c < count; c++) {
                    Component comp = parent.getComponent(r * columns + c);
                    if (colW > 0) comp.setSize(colW, comp.getHeight());
                    Dimension p = comp.getPreferredSize();
                    rowH = Math.max(rowH, p.height);
                    maxW = Math.max(maxW, p.width);
                }
                h += rowH + (r > 0 ? gap : 0);
            }
            w = maxW * columns + gap * (columns - 1);
        } else {
            for (Component c : parent.getComponents()) {
                if (!c.isVisible()) continue;
                if (vertical && innerW > 0) c.setSize(innerW, c.getHeight()); // texte qui se replie selon la largeur
                Dimension p = c.getPreferredSize();
                if (vertical) { w = Math.max(w, p.width); h += p.height; }
                else { w += p.width; h = Math.max(h, p.height); }
                n++;
            }
            if (n > 1) { if (vertical) h += gap * (n - 1); else w += gap * (n - 1); }
        }
        return new Dimension(w + in.left + in.right, h + in.top + in.bottom);
    }

    @Override
    public void layoutContainer(Container parent) {
        Insets in = parent.getInsets();
        int x = in.left, y = in.top;
        int W = parent.getWidth() - in.left - in.right;
        int H = parent.getHeight() - in.top - in.bottom;

        if (columns > 0) {
            int count = parent.getComponentCount();
            int colW = (W - gap * (columns - 1)) / columns;
            int rows = (count + columns - 1) / columns;
            for (int r = 0; r < rows; r++) {
                int rowH = 0;
                for (int c = 0; c < columns && r * columns + c < count; c++) {
                    Component comp = parent.getComponent(r * columns + c);
                    comp.setSize(colW, comp.getHeight());
                    rowH = Math.max(rowH, comp.getPreferredSize().height);
                }
                for (int c = 0; c < columns && r * columns + c < count; c++) {
                    int cx = x + c * (colW + gap);
                    if (com.ebanking.common.I18n.rtl()) cx = parent.getWidth() - cx - colW; // colonnes de droite à gauche
                    parent.getComponent(r * columns + c).setBounds(cx, y, colW, rowH);
                }
                y += rowH + gap;
            }
            return;
        }

        if (vertical) {
            for (Component c : parent.getComponents()) {
                if (!c.isVisible()) continue;
                c.setSize(W, c.getHeight());
                int h = c.getPreferredSize().height;
                c.setBounds(x, y, W, h);
                y += h + gap;
            }
            return;
        }

        int fixed = 0, flexCount = 0, n = 0;
        for (Component c : parent.getComponents()) {
            if (!c.isVisible()) continue;
            n++;
            if (isFlex(c)) flexCount++; else fixed += c.getPreferredSize().width;
        }
        int free = W - fixed - gap * Math.max(0, n - 1);
        int flexW = flexCount > 0 ? Math.max(0, free / flexCount) : 0;
        for (Component c : parent.getComponents()) {
            if (!c.isVisible()) continue;
            Dimension p = c.getPreferredSize();
            int w = isFlex(c) ? flexW : p.width;
            int h = isFlex(c) ? H : Math.min(p.height, H);
            int cx = com.ebanking.common.I18n.rtl() ? parent.getWidth() - x - w : x; // en arabe : de droite à gauche
            c.setBounds(cx, y + (H - h) / 2, w, h);
            x += w + gap;
        }
    }
}
