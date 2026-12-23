package com.ebanking.client;

import com.ebanking.common.Format;
import com.ebanking.ui.*;

import javax.swing.*;

/** Champ « numéro de compte » qui vérifie le titulaire auprès du serveur dès que les 14 chiffres sont saisis. */
class AccountLookup {

    final Field field;
    final JPanel status;
    private final UI.IconBadge icon = new UI.IconBadge(Icons.PERSON, Theme.TERTIARY, 30);
    private final JLabel name;
    private final String hint;
    private String verified, verifiedName;
    private Runnable onVerified = () -> { };

    AccountLookup(Session s, String label, String hint) {
        this.hint = hint;
        field = new Field(label, "14 chiffres");
        name = UI.label(hint, 14, Theme.REGULAR, Theme.SECONDARY);
        status = Stack.h(10, icon, Stack.flex(name));
        field.onChange(() -> {
            String d = Format.digits(field.text());
            verified = null;
            if (d.length() < 14) {
                show(Icons.PERSON, Theme.TERTIARY, d.isEmpty() ? hint : (14 - d.length()) + " chiffre(s) restant(s)", Theme.SECONDARY);
                return;
            }
            if (d.length() > 14) {
                show(Icons.ALERT, Theme.RED, "Un numéro de compte comporte exactement 14 chiffres.", Theme.RED_TEXT);
                return;
            }
            if (d.equals(s.account.accountNumber)) {
                show(Icons.ALERT, Theme.ORANGE, "C'est votre propre compte.", Theme.ORANGE_TEXT);
                return;
            }
            name.setText("Vérification…");
            UI.async(() -> s.bank().lookupHolder(s.token, d), n -> {
                if (!Format.digits(field.text()).equals(d)) return; // la saisie a changé entre-temps
                verified = d;
                verifiedName = n;
                show(Icons.CHECK, Theme.GREEN_TEXT, "Titulaire : " + n, Theme.LABEL);
                onVerified.run();
            }, msg -> {
                if (Format.digits(field.text()).equals(d)) show(Icons.ALERT, Theme.RED, msg, Theme.RED_TEXT);
            });
        });
    }

    private void show(Icons i, java.awt.Color tint, String text, java.awt.Color color) {
        icon.set(i, tint);
        name.setText(text);
        name.setForeground(color);
    }

    AccountLookup onVerified(Runnable r) { onVerified = r; return this; }

    /** Numéro vérifié, ou null. */
    String account() { return verified; }
    String holder() { return verifiedName; }

    void set(String account) { field.setText(Format.account(account)); }

    void clear() { field.setText(""); show(Icons.PERSON, Theme.TERTIARY, hint, Theme.SECONDARY); }
}
