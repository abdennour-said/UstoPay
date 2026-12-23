package com.ebanking.ui;

import com.ebanking.common.I18n;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicToolTipUI;
import java.beans.PropertyChangeListener;

/** Infobulles aux couleurs du thème, dont le texte est traduit dans la langue de l'interface. */
public class TipUI extends BasicToolTipUI {

    public static ComponentUI createUI(JComponent c) { return new TipUI(); }

    private final PropertyChangeListener translate = e -> {
        JToolTip tip = (JToolTip) e.getSource();
        String text = (String) e.getNewValue();
        String t = I18n.tr(text);
        if (t != null && !t.equals(text)) tip.setTipText(t);
    };

    @Override public void installUI(JComponent c) {
        super.installUI(c);
        c.setOpaque(true);
        c.setBackground(Theme.dark ? new java.awt.Color(0x3A3A3C) : java.awt.Color.WHITE);
        c.setForeground(Theme.LABEL);
        c.setFont(Theme.font(12, Theme.REGULAR));
        c.setBorder(new CompoundBorder(new LineBorder(Theme.SEPARATOR, 1, true), new EmptyBorder(4, 8, 4, 8)));
        c.addPropertyChangeListener("tiptext", translate);
    }

    @Override public void uninstallUI(JComponent c) {
        c.removePropertyChangeListener("tiptext", translate);
        super.uninstallUI(c);
    }
}
