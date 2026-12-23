package com.ebanking.client;

import com.ebanking.common.Currency;
import com.ebanking.common.ExchangeRates;
import com.ebanking.common.Format;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import java.awt.*;

/** Consultation des taux de change euro / dinar / dollar (fonctionnalité 5) + convertisseur en direct. */
class RatesPage extends JPanel {

    private ExchangeRates rates;

    RatesPage(ClientShell shell) {
        super(new BorderLayout());
        setOpaque(false);

        JPanel cards = Stack.cols(2, 16);
        JLabel updated = UI.caption(" ");

        Field amount = new Field("Montant", "100");
        amount.setText("100");
        Segmented from = new Segmented(1, "DZD", "EUR", "USD");
        Segmented to = new Segmented(0, "DZD", "EUR", "USD");
        Button swap = new Button(null, Icons.TRANSFER, Button.Style.SECONDARY, true);
        swap.setToolTipText("Inverser");
        JLabel result = UI.label("…", 32, Theme.BOLD, Theme.LABEL);
        JLabel detail = UI.caption(" ");

        Runnable convert = () -> {
            if (rates == null) return;
            Currency f = Currency.values()[from.getSelected()], t = Currency.values()[to.getSelected()];
            double v = Format.parseAmount(amount.text());
            if (Double.isNaN(v)) { result.setText("—"); detail.setText("Saisissez un montant valide."); return; }
            double r = rates.convert(v, f, t);
            result.setText(Format.money(r, t));
            detail.setText(Format.money(v, f) + " = " + Format.money(r, t)
                    + "  ·  1 " + f + " = " + Format.number4(rates.convert(1, f, t)) + " " + t);
        };
        amount.onChange(convert);
        from.onChange(i -> convert.run());
        to.onChange(i -> convert.run());
        swap.onClick(() -> { int a = from.getSelected(); from.setSelected(to.getSelected()); to.setSelected(a); });

        JPanel pickers = Stack.h(12, Stack.v(6, UI.caption("De"), from), swap, Stack.v(6, UI.caption("Vers"), to));

        add(ClientShell.page(
                ClientShell.header("Taux de change", "Cours de la banque, en dinars algériens.", null),
                cards,
                updated,
                ClientShell.section("Convertisseur", amount, Stack.h(0, pickers), UI.separator(), result, detail)));

        UI.async(() -> shell.session.bank().getExchangeRates(), r -> {
            rates = r;
            cards.removeAll();
            cards.add(rateCard(r, Currency.EUR));
            cards.add(rateCard(r, Currency.USD));
            cards.revalidate();
            updated.setText("Mis à jour le " + r.updatedAt.format(Format.DATE_TIME)
                    + " · Achat : la banque vous achète la devise · Vente : la banque vous la vend.");
            convert.run();
        }, shell::fail);
    }

    private static JComponent rateCard(ExchangeRates r, Currency c) {
        UI.Card card = new UI.Card(20, 10);
        JLabel sym = UI.label(c.symbol, 22, Theme.BOLD, Theme.ACCENT);
        card.add(Stack.h(12, sym, Stack.v(0, UI.heading(c.label), UI.caption("1 " + c + " en DZD"))));
        card.add(Stack.cols(2, 12,
                Stack.v(2, UI.caption("Achat"), UI.label(Format.number(r.buy(c)), 22, Theme.BOLD, Theme.LABEL)),
                Stack.v(2, UI.caption("Vente"), UI.label(Format.number(r.sell(c)), 22, Theme.BOLD, Theme.LABEL))));
        card.add(UI.caption("1 000 DA = " + Format.money(r.convert(1000, Currency.DZD, c), c)));
        return card;
    }
}
