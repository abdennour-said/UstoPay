package com.ebanking.ui;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.function.Function;

/**
 * Champ de saisie : titre, zone arrondie avec anneau de focus animé, texte d'aide ou d'erreur.
 * Un validateur optionnel est exécuté à la sortie du champ (validation en ligne, pas seulement à l'envoi).
 */
public class Field extends JPanel {

    private final JLabel title;
    private final JTextComponent input;
    private final UI.TextBlock note;
    private final Box box;
    private String helper = "";
    private boolean error;
    private Function<String, String> validator;

    public Field(String label, String placeholder) { this(label, placeholder, false); }

    public Field(String label, String placeholder, boolean password) {
        super(Stack.vertical(6));
        setOpaque(false);

        title = UI.label(label, 13, Theme.SEMIBOLD, Theme.SECONDARY);
        title.setVisible(label != null && !label.isEmpty());

        input = password ? new JPasswordField() : new JTextField();
        input.setFont(Theme.font(15, Theme.REGULAR));
        input.setForeground(Theme.LABEL);
        input.setCaretColor(Theme.ACCENT);
        input.setOpaque(false);
        input.setBorder(null);
        input.setSelectionColor(Theme.alpha(Theme.ACCENT, 0.25));
        input.setSelectedTextColor(Theme.LABEL);
        input.setMargin(new Insets(0, 0, 0, 0));

        box = new Box(input, com.ebanking.common.I18n.tr(placeholder));
        note = new UI.TextBlock("", 12, Theme.REGULAR, Theme.SECONDARY);
        note.setVisible(false);

        add(title);
        add(box);
        add(note);

        input.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { box.focus.setTarget(1); }
            @Override public void focusLost(FocusEvent e) {
                box.focus.setTarget(0);
                if (validator != null && !text().isEmpty()) validateNow();
            }
        });
        onChange(() -> { if (error) setError(null); box.repaint(); });
    }

    public JTextComponent input() { return input; }
    public String text() { return input instanceof JPasswordField ? new String(((JPasswordField) input).getPassword()) : input.getText().trim(); }
    public void setText(String t) { input.setText(t); }
    public Field suffix(String s) { box.suffix = com.ebanking.common.I18n.tr(s); box.revalidate(); return this; }
    public Field helper(String h) { helper = h == null ? "" : h; if (!error) showNote(helper, Theme.SECONDARY); return this; }
    public Field validator(Function<String, String> v) { validator = v; return this; }
    public void setEditable(boolean b) { input.setEditable(b); box.repaint(); }

    /** Exécute le validateur ; renvoie true si le champ est valide. */
    public boolean validateNow() {
        if (validator == null) return true;
        String msg = validator.apply(text());
        setError(msg);
        return msg == null;
    }

    public void setError(String msg) {
        error = msg != null;
        if (error) showNote(msg, Theme.RED_TEXT); else showNote(helper, Theme.SECONDARY);
        box.repaint();
    }

    private void showNote(String s, Color c) {
        note.setText(s == null ? "" : s);
        note.setForeground(c);
        note.setVisible(s != null && !s.isEmpty());
        revalidate();
    }

    public Field onChange(Runnable r) {
        input.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { r.run(); }
            public void removeUpdate(DocumentEvent e) { r.run(); }
            public void changedUpdate(DocumentEvent e) { r.run(); }
        });
        return this;
    }

    public Field onEnter(Runnable r) {
        if (input instanceof JTextField) ((JTextField) input).addActionListener(e -> r.run());
        return this;
    }

    public void focus() { input.requestFocusInWindow(); }

    /** Zone de saisie arrondie. */
    private class Box extends JPanel {
        final Spring focus = Spring.ui(0, this::repaint);
        final String placeholder;
        String suffix;

        Box(JTextComponent input, String placeholder) {
            super(new BorderLayout());
            this.placeholder = placeholder;
            setOpaque(false);
            setBorder(new EmptyBorder(0, 14, 0, 14));
            add(input, BorderLayout.CENTER);
            setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mousePressed(java.awt.event.MouseEvent e) { input.requestFocusInWindow(); }
            });
        }

        @Override public Dimension getPreferredSize() { return new Dimension(160, 46); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int w = getWidth(), h = getHeight();
            double f = focus.value;
            Color ring = error ? Theme.RED : Theme.ACCENT;
            // Dans une carte blanche : fond gris ; directement sur le fond gris : fond blanc + filet.
            boolean onCard = SwingUtilities.getAncestorOfClass(UI.Card.class, this) != null;
            Color rest = onCard ? Theme.FILL : Theme.FIELD;
            g.setColor(input.isEditable() ? Theme.mix(rest, Theme.FIELD, f) : Theme.FILL);
            g.fillRoundRect(0, 0, w, h, 22, 22);
            if (!onCard && !error && f < 0.99) {
                g.setStroke(new BasicStroke(1f));
                g.setColor(Theme.alpha(Theme.HAIRLINE, (Theme.HAIRLINE.getAlpha() / 255.0) * (1 - f)));
                g.drawRoundRect(0, 0, w - 1, h - 1, 22, 22);
            }
            if (error || f > 0.01) {
                g.setStroke(new BasicStroke(1.6f));
                g.setColor(Theme.alpha(ring, error ? 0.9 : 0.9 * f));
                g.drawRoundRect(1, 1, w - 3, h - 3, 20, 20);
            }
            g.setFont(input.getFont());
            FontMetrics fm = g.getFontMetrics();
            int baseline = (h - fm.getHeight()) / 2 + fm.getAscent();
            if (input.getDocument().getLength() == 0 && placeholder != null) {
                g.setColor(Theme.TERTIARY);
                g.drawString(placeholder, Settings.x(14 + 2, fm.stringWidth(placeholder), w), baseline);
            }
            if (suffix != null) {
                g.setColor(Theme.SECONDARY);
                g.drawString(suffix, Settings.x(w - 14 - fm.stringWidth(suffix), fm.stringWidth(suffix), w), baseline);
            }
            g.dispose();
        }

        @Override public Insets getInsets() {
            Insets i = super.getInsets();
            if (suffix != null) {
                int sw = getFontMetrics(input.getFont()).stringWidth(suffix) + 10;
                return com.ebanking.common.I18n.rtl() ? new Insets(i.top, i.left + sw, i.bottom, i.right)
                        : new Insets(i.top, i.left, i.bottom, i.right + sw);
            }
            return i;
        }
    }
}
