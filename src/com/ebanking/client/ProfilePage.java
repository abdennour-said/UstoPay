package com.ebanking.client;

import com.ebanking.common.AccountInfo;
import com.ebanking.common.Format;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import java.awt.*;

/** Informations personnelles (consultation + modification) et changement de mot de passe. */
class ProfilePage extends JPanel {

    ProfilePage(ClientShell shell) {
        super(new BorderLayout());
        setOpaque(false);
        Session s = shell.session;
        AccountInfo a = s.account;

        JComponent identity = ClientShell.section("Informations personnelles", UI.separated(java.util.Arrays.asList(
                UI.infoRow("Titulaire", a.fullName()),
                UI.infoRow("Numéro de compte", Format.account(a.accountNumber)),
                UI.infoRow("Date de naissance", a.birthDate.format(Format.DATE) + " (" + a.age() + " ans)"),
                UI.infoRow("Client depuis", a.createdAt.format(Format.DATE)))));

        Field email = new Field("E-mail", "");
        email.setText(a.email);
        Field phone = new Field("Téléphone", "");
        phone.setText(a.phone);
        Field address = new Field("Adresse", "");
        address.setText(a.address);
        Field salary = new Field("Salaire mensuel net", "0,00").suffix("DA");
        salary.setText(Format.number(a.monthlySalary).replace(" ", ""));
        Button save = Button.primary("Enregistrer");
        save.onClick(() -> {
            double sal = salary.text().isEmpty() ? 0 : Format.parseAmount(salary.text());
            if (Double.isNaN(sal)) { salary.setError("Montant invalide."); return; }
            save.setBusy(true);
            UI.async(() -> { s.bank().updateProfile(s.token, email.text(), phone.text(), address.text(), sal); return null; },
                    x -> { save.setBusy(false); shell.ok("Profil mis à jour"); s.refresh(); },
                    msg -> { save.setBusy(false); shell.fail(msg); });
        });

        Field old = new Field("Mot de passe actuel", "", true);
        Field pw1 = new Field("Nouveau mot de passe", "6 caractères, lettre + chiffre", true);
        Field pw2 = new Field("Confirmer", "", true);
        Button change = Button.secondary("Changer le mot de passe");
        change.onClick(() -> {
            if (!pw1.text().equals(pw2.text())) { pw2.setError("Les mots de passe ne correspondent pas."); return; }
            change.setBusy(true);
            UI.async(() -> { s.bank().changePassword(s.token, old.text(), pw1.text()); return null; }, x -> {
                change.setBusy(false);
                old.setText(""); pw1.setText(""); pw2.setText("");
                shell.ok("Mot de passe modifié");
            }, msg -> { change.setBusy(false); shell.fail(msg); });
        });

        add(ClientShell.page(
                ClientShell.header("Profil", "Vos informations et la sécurité de votre compte.", null),
                identity,
                ClientShell.section("Coordonnées", Stack.cols(2, 14, email, phone), address, salary, save),
                ClientShell.section("Sécurité", old, Stack.cols(2, 14, pw1, pw2), change),
                ClientShell.section("Préférences", PrefsPanel.full(shell::restyle)),
                ClientShell.section("Aide", Stack.h(12, Stack.flex(UI.caption("Découvrez chaque section de l'application, étape par étape.")),
                        new Button("Revoir le guide", Icons.SPARKLE, Button.Style.SECONDARY, false).onClick(shell::startGuide)))));
    }
}
