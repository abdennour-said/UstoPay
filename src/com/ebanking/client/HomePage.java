package com.ebanking.client;

import com.ebanking.common.*;
import com.ebanking.common.Currency;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import java.awt.*;
import java.time.LocalTime;
import java.util.List;

/** Accueil : solde, actions rapides, dernières opérations, taux du jour. */
class HomePage extends JPanel {

    HomePage(ClientShell shell) {
        super(new BorderLayout());
        setOpaque(false);
        Session s = shell.session;
        AccountInfo a = s.account;

        int hour = LocalTime.now().getHour();
        String hello = (hour >= 18 || hour < 5 ? "Bonsoir, " : "Bonjour, ") + a.firstName;

        Widgets.BalanceCard card = new Widgets.BalanceCard();
        card.set(a.balance, a.fullName(), a.accountNumber);
        s.onAccount(x -> card.set(x.balance, x.fullName(), x.accountNumber));

        Button dep = new Button("Versement", Icons.PLUS, Button.Style.SECONDARY, false).onClick(() -> shell.goCash(0));
        Button wit = new Button("Retrait", Icons.MINUS, Button.Style.SECONDARY, false).onClick(() -> shell.goCash(1));
        Button tra = new Button("Virement", Icons.TRANSFER, Button.Style.SECONDARY, false).onClick(() -> shell.go(ClientShell.TRANSFER));
        Button cre = new Button("Crédit", Icons.PERCENT, Button.Style.SECONDARY, false).onClick(() -> shell.go(ClientShell.CREDIT));
        UI.TextBlock fx = new UI.TextBlock(" ", 13, Theme.REGULAR, Theme.SECONDARY);
        Runnable fxText = () -> fx.setText("Comptes devises : " + Format.money(s.account.balanceEur, Currency.EUR)
                + " · " + Format.money(s.account.balanceUsd, Currency.USD));
        fxText.run();
        Button fxBtn = new Button("Mes comptes", null, Button.Style.PLAIN, true).onClick(() -> shell.go(ClientShell.ACCOUNTS));
        JComponent actions = ClientShell.section("Actions rapides", Stack.cols(2, 10, dep, wit, tra, cre),
                Stack.h(6, Stack.flex(fx), fxBtn),
                UI.caption("Client depuis le " + a.createdAt.format(Format.DATE)));

        JPanel recent = Stack.v(0, UI.empty(Icons.LIST, "Chargement…"));
        Button all = new Button("Tout voir", null, Button.Style.PLAIN, true).onClick(() -> shell.go(ClientShell.STATEMENT));
        JComponent recentCard = ClientShell.section(null, Stack.h(8, Stack.flex(UI.heading("Dernières opérations")), all), recent);

        JLabel eur = UI.label("…", 15, Theme.SEMIBOLD, Theme.LABEL);
        JLabel usd = UI.label("…", 15, Theme.SEMIBOLD, Theme.LABEL);
        Button more = new Button("Convertir", null, Button.Style.PLAIN, true).onClick(() -> shell.go(ClientShell.RATES));
        JComponent rates = ClientShell.section(null, Stack.h(8, Stack.flex(UI.heading("Taux du jour")), more),
                Stack.cols(2, 12, rate("1 € =", eur), rate("1 $ =", usd)));

        add(ClientShell.page(
                ClientShell.header(hello, "Voici l'état de votre compte.", null),
                Stack.cols(2, 20, card, actions),
                rates,
                recentCard));

        Runnable loadRecent = () -> UI.async(() -> s.bank().getStatement(s.token), (List<Transaction> l) -> {
            recent.removeAll();
            recent.add(Widgets.txList(l.subList(0, Math.min(5, l.size()))));
            recent.revalidate();
            recent.repaint();
        }, shell::fail);
        loadRecent.run();
        s.onAccount(x -> { fxText.run(); loadRecent.run(); });
        UI.async(() -> s.bank().getExchangeRates(), r -> {
            eur.setText(Format.money(r.mid(Currency.EUR)));
            usd.setText(Format.money(r.mid(Currency.USD)));
        }, shell::fail);
    }

    private static JComponent rate(String label, JLabel value) {
        return Stack.v(2, UI.caption(label), value);
    }
}
