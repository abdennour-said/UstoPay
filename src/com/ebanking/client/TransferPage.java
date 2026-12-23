package com.ebanking.client;

import com.ebanking.common.Format;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import java.awt.*;

/**
 * Virement compte à compte (fonctionnalité 4).
 * Le bénéficiaire est vérifié dès que les 14 chiffres sont saisis ; le virement est confirmé dans une feuille
 * car il est irréversible.
 */
class TransferPage extends JPanel {

    private String verifiedAccount, verifiedName;

    TransferPage(ClientShell shell) {
        super(new BorderLayout());
        setOpaque(false);
        Session s = shell.session;

        Field to = new Field("Compte bénéficiaire", "14 chiffres");
        UI.IconBadge benIcon = new UI.IconBadge(Icons.PERSON, Theme.TERTIARY, 30);
        JLabel benName = UI.label("Saisissez le numéro du compte à créditer.", 14, Theme.REGULAR, Theme.SECONDARY);
        JPanel beneficiary = Stack.h(10, benIcon, Stack.flex(benName));

        Field amount = new Field("Montant", "0,00").suffix("DA");
        Field motif = new Field("Motif", "Ex. : loyer de décembre");
        JLabel preview = UI.label(" ", 14, Theme.MEDIUM, Theme.SECONDARY);
        Button go = Button.primary("Continuer");

        to.onChange(() -> {
            String d = Format.digits(to.text());
            verifiedAccount = null;
            if (d.length() < 14) {
                benIcon.set(Icons.PERSON, Theme.TERTIARY);
                benName.setText(d.isEmpty() ? "Saisissez le numéro du compte à créditer." : (14 - d.length()) + " chiffre(s) restant(s)");
                benName.setForeground(Theme.SECONDARY);
                return;
            }
            if (d.length() > 14) {
                benIcon.set(Icons.ALERT, Theme.RED);
                benName.setText("Un numéro de compte comporte exactement 14 chiffres.");
                benName.setForeground(Theme.RED_TEXT);
                return;
            }
            if (d.equals(s.account.accountNumber)) {
                benIcon.set(Icons.ALERT, Theme.ORANGE);
                benName.setText("C'est votre propre compte.");
                benName.setForeground(Theme.ORANGE_TEXT);
                return;
            }
            benName.setText("Vérification…");
            UI.async(() -> s.bank().lookupHolder(s.token, d), name -> {
                if (!Format.digits(to.text()).equals(d)) return; // la saisie a changé entre-temps
                verifiedAccount = d;
                verifiedName = name;
                benIcon.set(Icons.CHECK, Theme.GREEN_TEXT);
                benName.setText("Bénéficiaire : " + name);
                benName.setForeground(Theme.LABEL);
            }, msg -> {
                if (!Format.digits(to.text()).equals(d)) return;
                benIcon.set(Icons.ALERT, Theme.RED);
                benName.setText(msg);
                benName.setForeground(Theme.RED_TEXT);
            });
        });

        Runnable updatePreview = () -> {
            double v = Format.parseAmount(amount.text());
            double bal = s.account.balance;
            if (amount.text().isEmpty()) { preview.setText("Disponible : " + Format.money(bal)); preview.setForeground(Theme.SECONDARY); }
            else if (Double.isNaN(v) || v <= 0) { preview.setText("Montant invalide."); preview.setForeground(Theme.RED_TEXT); }
            else if (v > bal) { preview.setText("Solde insuffisant : " + Format.money(bal) + " disponibles."); preview.setForeground(Theme.RED_TEXT); }
            else { preview.setText("Solde après virement : " + Format.money(bal - v)); preview.setForeground(Theme.LABEL); }
        };
        amount.onChange(updatePreview);
        s.onAccount(a -> updatePreview.run());
        updatePreview.run();

        // Bénéficiaires enregistrés : un clic remplit le numéro.
        JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        chips.setOpaque(false);
        UI.async(() -> s.bank().getBeneficiaries(s.token), l -> {
            for (com.ebanking.common.Beneficiary b : l) {
                if (chips.getComponentCount() >= 6) break;
                chips.add(new Button(b.display(), Icons.STAR, Button.Style.SECONDARY, true).onClick(() -> {
                    to.setText(Format.account(b.accountNumber));
                    amount.focus();
                }));
            }
            Button manage = new Button(l.isEmpty() ? "Enregistrer un bénéficiaire" : "Gérer", null, Button.Style.PLAIN, true);
            manage.onClick(() -> shell.go(ClientShell.BENEFICIARIES));
            chips.add(manage);
            chips.revalidate();
            chips.repaint();
        }, shell::fail);

        go.onClick(() -> {
            double v = Format.parseAmount(amount.text());
            if (s.account.frozen()) { shell.fail("Compte bloqué : virement impossible."); return; }
            if (verifiedAccount == null) { to.setError("Bénéficiaire non vérifié."); to.focus(); return; }
            if (Double.isNaN(v) || v <= 0) { amount.setError("Montant invalide."); amount.focus(); return; }
            if (v > s.account.balance) { amount.setError("Solde insuffisant."); amount.focus(); return; }
            String acc = verifiedAccount, name = verifiedName;
            Sheet.confirmWithPassword(this, Icons.TRANSFER, Theme.ACCENT, "Confirmer le virement",
                    "Vous allez virer " + Format.money(v) + " à " + name + " (compte " + Format.account(acc) + ")."
                            + (motif.text().isEmpty() ? "" : "\nMotif : " + motif.text())
                            + "\n\nUn virement exécuté ne peut pas être annulé.",
                    "Virer " + Format.money(v), false, pw -> s.bank().transfer(s.token, pw, acc, v, motif.text()), t -> {
                            go.setBusy(false);
                            amount.setText("");
                            motif.setText("");
                            shell.ok("Virement de " + Format.money(v) + " envoyé à " + name);
                            s.refresh();
                        }, msg -> shell.fail(msg));
        });

        add(ClientShell.page(
                ClientShell.header("Virement", "Transférez de l'argent vers un autre compte UstoPay.", null),
                ClientShell.section("Bénéficiaire", chips, to, beneficiary),
                ClientShell.section("Montant", amount, motif, preview, go)));
        String prefill = s.transferTo;
        if (prefill != null) {
            to.setText(Format.account(prefill));
            SwingUtilities.invokeLater(amount::focus);
        } else {
            SwingUtilities.invokeLater(to::focus);
        }
    }
}
