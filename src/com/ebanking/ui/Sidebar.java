package com.ebanking.ui;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Barre latérale de navigation. La pastille de sélection glisse d'un élément à l'autre
 * avec un ressort amorti ; les éléments réagissent dès l'appui.
 */
public class Sidebar extends JPanel {

    private final List<Item> items = new ArrayList<>();
    private final JPanel list = new JPanel(null);
    private final Spring pillY = Spring.ui(0, this::repaintList);
    private int selected = -1;
    private IntConsumer onSelect;

    private static final int ITEM_H = 38, ITEM_GAP = 2;

    public Sidebar(int topInset, JComponent header, JComponent footer) {
        super(new BorderLayout());
        setPreferredSize(new Dimension(248, 600));
        setBorder(new EmptyBorder(topInset + 14, 12, 14, 12));
        setOpaque(false);

        list.setOpaque(false);
        JPanel top = Stack.v(18);
        if (header != null) top.add(header);
        add(top, BorderLayout.NORTH);
        JPanel center = new JPanel(new BorderLayout());
        center.setOpaque(false);
        center.setBorder(new EmptyBorder(18, 0, 0, 0));
        center.add(list, BorderLayout.NORTH);
        add(center, BorderLayout.CENTER);
        if (footer != null) add(footer, BorderLayout.SOUTH);

        list.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { layoutItems(); }
        });
    }

    private void repaintList() { repaint(); }

    public Sidebar onSelect(IntConsumer c) { onSelect = c; return this; }

    public int add(Icons icon, String label) {
        Item it = new Item(items.size(), icon, label);
        items.add(it);
        list.add(it);
        list.setPreferredSize(new Dimension(200, items.size() * (ITEM_H + ITEM_GAP)));
        layoutItems();
        return it.index;
    }

    public void setBadge(int index, int count) {
        Item it = items.get(index);
        if (it.badge != count) { it.badge = count; it.repaint(); }
    }

    public int getSelected() { return selected; }

    /** Élément n° index (pour le guide de découverte, qui le met en lumière). */
    public JComponent item(int index) { return items.get(index); }

    public void select(int index) {
        if (index == selected) return;
        int y = index * (ITEM_H + ITEM_GAP);
        if (selected < 0) pillY.snap(y); else pillY.setTarget(y);
        selected = index;
        for (Item it : items) it.repaint();
        if (onSelect != null) onSelect.accept(index);
    }

    private void layoutItems() {
        int w = list.getWidth();
        for (Item it : items) it.setBounds(0, it.index * (ITEM_H + ITEM_GAP), w, ITEM_H);
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = Theme.hq(g0);
        g.setColor(Theme.SIDEBAR);
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(Theme.HAIRLINE);
        g.fillRect(com.ebanking.common.I18n.rtl() ? 0 : getWidth() - 1, 0, 1, getHeight());
        // pastille de sélection, dessinée sous les éléments
        if (selected >= 0) {
            Point p = SwingUtilities.convertPoint(list, 0, (int) Math.round(pillY.value), this);
            g.setColor(Theme.THUMB);
            Theme.shadow(g, p.x, p.y, list.getWidth(), ITEM_H, 20, 3, 0.07);
            g.fillRoundRect(p.x, p.y, list.getWidth(), ITEM_H, 20, 20);
        }
        g.dispose();
    }

    private class Item extends JComponent {
        final int index;
        final Icons icon;
        final String label;
        int badge;
        final Spring hover = Spring.ui(0, this::repaint);
        final Spring press = new Spring(0, 0.2, 1.0, this::repaint);

        Item(int index, Icons icon, String label) {
            this.index = index;
            this.icon = icon;
            this.label = com.ebanking.common.I18n.tr(label);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(Theme.font(14, Theme.MEDIUM));
            MouseAdapter m = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    press.snap(1);
                    select(Item.this.index); // navigation dès l'appui : zéro latence perçue
                }
                @Override public void mouseReleased(MouseEvent e) { press.setTarget(0); }
                @Override public void mouseEntered(MouseEvent e) { hover.setTarget(1); }
                @Override public void mouseExited(MouseEvent e) { hover.setTarget(0); }
            };
            addMouseListener(m);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            boolean sel = index == selected;
            if (!sel && (hover.value > 0.01 || press.value > 0.01)) {
                g.setColor(Theme.alpha(Theme.OVERLAY, (12 * hover.value + 14 * press.value) / 255.0 * (Theme.dark ? 1.6 : 1)));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 20, 20);
            }
            Color c = sel ? Theme.ACCENT : Theme.LABEL;
            int w = getWidth();
            icon.paint(g, Settings.x(12, 19, w), (getHeight() - 19) / 2.0, 19, sel ? Theme.ACCENT : Theme.SECONDARY);
            g.setFont(sel ? Theme.font(14, Theme.SEMIBOLD) : getFont());
            g.setColor(c);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(label, Settings.x(42, fm.stringWidth(label), w), (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            if (badge > 0) {
                String b = badge > 99 ? "99+" : String.valueOf(badge);
                g.setFont(Theme.font(12, Theme.BOLD));
                FontMetrics bf = g.getFontMetrics();
                int bw = Math.max(20, bf.stringWidth(b) + 12), bh = 20;
                int bx = Settings.x(getWidth() - bw - 10, bw, w), by = (getHeight() - bh) / 2;
                g.setColor(Theme.RED);
                g.fillRoundRect(bx, by, bw, bh, bh, bh);
                g.setColor(Color.WHITE);
                g.drawString(b, bx + (bw - bf.stringWidth(b)) / 2, by + (bh - bf.getHeight()) / 2 + bf.getAscent());
            }
            g.dispose();
        }
    }

    /** En-tête : logo + nom de l'application. */
    public static JComponent brand(String name, String subtitle) {
        JComponent logo = Brand.logo(38);
        JPanel text = Stack.v(0, UI.label(name, 16, Theme.BOLD, Theme.LABEL), UI.label(subtitle, 12, Theme.REGULAR, Theme.SECONDARY));
        JPanel p = Stack.h(10, logo, text);
        p.setBorder(new EmptyBorder(0, 6, 0, 0));
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.add(p, BorderLayout.LINE_START);
        return wrap;
    }
}
