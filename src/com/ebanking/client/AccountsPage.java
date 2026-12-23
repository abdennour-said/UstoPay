package com.ebanking.client;

import com.ebanking.common.*;
import com.ebanking.common.Currency;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Comptes en devises : compte courant en dinars + comptes en euros et en dollars.
 * Le change entre les comptes se fait au cours de la banque (achat / vente).
 */
class AccountsPage extends JPanel {

    private final ClientShell shell;
    private final Session s;
    private ExchangeRates rates;
    private List<Transaction> all = new ArrayList<>();
    private final JLabel[] balances = new JLabel[3];
    private final JLabel[] approx = new JLabel[3];
    private final JPanel history = Stack.v(0, UI.empty(Icons.LIST, "Chargement…"));
    private final Segmented historyCur = new Segmented(1, "Dinars", "Euros", "Dollars");

    AccountsPage(ClientShell shell) {
        super(new BorderLayout());
        this.shell = shell;
        this.s = shell.session;
        setOpaque(false);

        JPanel cards = Stack.cols(3, 16);
        for (Currency c : Currency.values()) cards.add(accountCard(c));

        // ---- change entre comptes
        Segmented from = new Segmented(0, "DZD", "EUR", "USD");
        Segmented to = new Segmented(1, "DZD", "EUR", "USD");
        Button swap = new Button(null, Icons.TRANSFER, Button.Style.SECONDARY, true);
        swap.setToolTipText("Inverser");
        Field amount = new Field("Montant à changer", "0,00").suffix("DA");
        JLabel receive = UI.label("—", 26, Theme.BOLD, Theme.LABEL);
        JLabel detail = UI.caption(" ");
        Button go = Button.primary("Changer");

        Runnable update = () -> {
            Currency f = Currency.values()[from.getSelected()], t = Currency.values()[to.getSelected()];
            amount.suffix(f.symbol);
            double v = Format.parseAmount(amount.text());
            double avail = s.account.balance(f);
            go.setEnabled(false);
            if (rates == null) return;
            if (f == t) {
                receive.setText("—");
                detail.setText("Choisissez deux devises différentes.");
                detail.setForeground(Theme.RED_TEXT);
                return;
            }
            String rateText = "1 " + f + " = " + Format.number4(rates.convert(1, f, t)) + " " + t;
            if (amount.text().isEmpty() || Double.isNaN(v) || v <= 0) {
                receive.setText("—");
                detail.setText((amount.text().isEmpty() ? "" : "Montant invalide · ") + "Disponible : "
                        + Format.money(avail, f) + " · " + rateText);
                detail.setForeground(amount.text().isEmpty() ? Theme.SECONDARY : Theme.RED_TEXT);
                return;
            }
            double got = Math.floor(rates.convert(v, f, t) * 100) / 100.0;
            receive.setText(Format.money(got, t));
            if (v > avail + 1e-9) {
                detail.setText("Solde " + f + " insuffisant : " + Format.money(avail, f) + " disponibles.");
                detail.setForeground(Theme.RED_TEXT);
            } else {
                detail.setText("Vous recevrez sur votre compte " + t + " · " + rateText);
                detail.setForeground(Theme.SECONDARY);
                go.setEnabled(got > 0 && !s.account.frozen());
            }
        };
        from.onChange(i -> update.run());
        to.onChange(i -> update.run());
        amount.onChange(update);
        swap.onClick(() -> { int a = from.getSelected(); from.setSelected(to.getSelected()); to.setSelected(a); });

        go.onClick(() -> {
            Currency f = Currency.values()[from.getSelected()], t = Currency.values()[to.getSelected()];
            double v = Format.parseAmount(amount.text());
            if (rates == null || Double.isNaN(v) || v <= 0 || f == t) return;
            double got = Math.floor(rates.convert(v, f, t) * 100) / 100.0;
            Sheet.confirmWithPassword(this, Icons.CURRENCY, Theme.ACCENT, "Confirmer le change",
                    "Débit de " + Format.money(v, f) + " sur votre compte " + f.label.toLowerCase() + ".\n"
                            + "Crédit d'environ " + Format.money(got, t) + " sur votre compte " + t.label.toLowerCase() + ".\n\n"
                            + "Le montant exact est calculé par le serveur au cours en vigueur.",
                    "Changer " + Format.money(v, f), false, pw -> s.bank().exchange(s.token, pw, f, t, v), tx -> {
                            go.setBusy(false);
                            amount.setText("");
                            shell.ok("Change effectué : " + tx.label);
                            historyCur.setSelected(t.ordinal());
                            s.refresh();
                            load();
                        }, msg -> shell.fail(msg));
        });

        JComponent pickers = Stack.h(12, Stack.v(6, UI.caption("Depuis le compte"), from), swap,
                Stack.v(6, UI.caption("Vers le compte"), to));

        historyCur.onChange(i -> renderHistory());
        JPanel curRow = new JPanel(new BorderLayout());
        curRow.setOpaque(false);
        curRow.add(historyCur, BorderLayout.LINE_START);

        add(ClientShell.page(
                ClientShell.header("Mes comptes", "Compte courant en dinars et comptes en devises (euro, dollar).", null),
                cards,
                ClientShell.section("Change entre mes comptes", Stack.h(0, pickers), amount, UI.separator(),
                        Stack.v(2, UI.caption("Vous recevrez"), receive), detail, go),
                ClientShell.section("Opérations par compte", curRow, history)));

        s.onAccount(a -> { fillBalances(); update.run(); load(); });
        s.onEvent(n -> {
            if (n.kind == Notification.Kind.RATES) loadRates(update);
        });
        fillBalances();
        loadRates(update);
        load();
    }

    private JComponent accountCard(Currency c) {
        UI.Card card = new UI.Card(18, 6);
        JLabel sym = UI.label(c.symbol, 20, Theme.BOLD, Theme.ACCENT);
        String name = c == Currency.DZD ? "Compte courant" : c == Currency.EUR ? "Compte en euros" : "Compte en dollars";
        card.add(Stack.h(10, sym, Stack.v(0, UI.heading(name), UI.caption(c.label))));
        balances[c.ordinal()] = UI.label("—", 24, Theme.BOLD, Theme.LABEL);
        approx[c.ordinal()] = UI.caption(" ");
        card.add(balances[c.ordinal()]);
        card.add(approx[c.ordinal()]);
        return card;
    }

    private void fillBalances() {
        for (Currency c : Currency.values()) {
            double b = s.account.balance(c);
            balances[c.ordinal()].setText(Format.money(b, c));
            if (c == Currency.DZD) approx[c.ordinal()].setText("Compte n° " + Format.account(s.account.accountNumber));
            else if (rates != null) approx[c.ordinal()].setText("≈ " + Format.money(b * rates.buy(c)) + " au cours d'achat");
        }
    }

    private void loadRates(Runnable then) {
        UI.async(() -> s.bank().getExchangeRates(), r -> { rates = r; fillBalances(); then.run(); }, shell::fail);
    }

    private void load() {
        UI.async(() -> s.bank().getStatement(s.token), l -> { all = l; renderHistory(); }, shell::fail);
    }

    private void renderHistory() {
        Currency c = Currency.values()[historyCur.getSelected()];
        List<Transaction> l = new ArrayList<>();
        for (Transaction t : all) if (t.cur() == c && t.type != Transaction.Type.OPENING) l.add(t);
        history.removeAll();
        if (l.isEmpty()) history.add(UI.empty(Icons.WALLET, "Aucune opération sur ce compte"));
        else history.add(Widgets.txList(l.subList(0, Math.min(10, l.size()))));
        history.revalidate();
        history.repaint();
    }
}
