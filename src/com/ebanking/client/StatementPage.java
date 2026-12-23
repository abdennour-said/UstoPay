package com.ebanking.client;

import com.ebanking.common.*;
import com.ebanking.common.Currency;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Relevé de compte (fonctionnalité 2) : filtres par compte, période et sens ; export PDF et CSV. */
class StatementPage extends JPanel {

    private final ClientShell shell;
    private List<Transaction> all = new ArrayList<>();
    private final JPanel list = Stack.v(0, UI.empty(Icons.LIST, "Chargement…"));
    private final JLabel in = UI.label("–", 20, Theme.BOLD, Theme.GREEN_TEXT);
    private final JLabel out = UI.label("–", 20, Theme.BOLD, Theme.LABEL);
    private final JLabel count = UI.label("–", 20, Theme.BOLD, Theme.LABEL);
    private final Segmented filter = new Segmented(0, "Tout", "Entrées", "Sorties");
    private final Segmented currency = new Segmented(0, "Dinars", "Euros", "Dollars");
    private final Segmented period = new Segmented(0, "Tout", "Ce mois", "Mois dernier");

    StatementPage(ClientShell shell) {
        super(new BorderLayout());
        this.shell = shell;
        setOpaque(false);
        Session s = shell.session;

        Button pdf = new Button("Relevé PDF", Icons.DOWNLOAD, Button.Style.PRIMARY, true);
        pdf.onClick(this::exportPdf);
        Button export = new Button("CSV", Icons.DOWNLOAD, Button.Style.SECONDARY, true);
        export.setToolTipText("Exporter pour Excel");
        export.onClick(this::export);
        filter.onChange(i -> render());
        currency.onChange(i -> render());
        period.onChange(i -> render());

        JPanel filterRow = Stack.h(16, currency, period, filter);
        JPanel filterWrap = new JPanel(new BorderLayout());
        filterWrap.setOpaque(false);
        filterWrap.add(filterRow, BorderLayout.LINE_START);

        add(ClientShell.page(
                ClientShell.header("Relevé de compte", "Compte n° " + Format.account(s.account.accountNumber), Stack.h(8, export, pdf)),
                Stack.cols(3, 16, stat("Entrées", in), stat("Sorties", out), stat("Opérations", count)),
                filterWrap,
                ClientShell.section(null, list)));

        UI.async(() -> s.bank().getStatement(s.token), l -> { all = l; render(); }, shell::fail);
        s.onAccount(a -> UI.async(() -> s.bank().getStatement(s.token), l -> { all = l; render(); }, shell::fail));
    }

    private Currency cur() { return Currency.values()[currency.getSelected()]; }

    private LocalDate from() {
        LocalDate m = LocalDate.now().withDayOfMonth(1);
        return period.getSelected() == 1 ? m : period.getSelected() == 2 ? m.minusMonths(1) : null;
    }

    private LocalDate to() {
        LocalDate m = LocalDate.now().withDayOfMonth(1);
        return period.getSelected() == 2 ? m.minusDays(1) : null;
    }

    private String periodLabel() {
        java.time.format.DateTimeFormatter f = Format.pattern("MMMM yyyy");
        if (period.getSelected() == 0) return "depuis l'ouverture";
        return from().format(f);
    }

    /** Opérations de la devise et de la période choisies (sans le filtre entrées/sorties). */
    private List<Transaction> inPeriod() {
        List<Transaction> l = new ArrayList<>();
        LocalDate f = from(), t = to();
        for (Transaction x : all) {
            if (x.cur() != cur()) continue;
            LocalDate d = x.date.toLocalDate();
            if (f != null && d.isBefore(f)) continue;
            if (t != null && d.isAfter(t)) continue;
            l.add(x);
        }
        return l;
    }

    private static JComponent stat(String title, JLabel v) {
        UI.Card c = new UI.Card(16, 4);
        c.add(UI.caption(title));
        c.add(v);
        return c;
    }

    private List<Transaction> filtered() {
        List<Transaction> l = new ArrayList<>();
        for (Transaction t : inPeriod()) {
            if (filter.getSelected() == 1 && t.amount <= 0) continue;
            if (filter.getSelected() == 2 && t.amount >= 0) continue;
            l.add(t);
        }
        return l;
    }

    private void render() {
        double sumIn = 0, sumOut = 0;
        for (Transaction t : inPeriod()) { if (t.amount > 0) sumIn += t.amount; else sumOut -= t.amount; }
        in.setText(Format.money(sumIn, cur()));
        out.setText(Format.money(sumOut, cur()));
        List<Transaction> l = filtered();
        count.setText(String.valueOf(l.size()));
        list.removeAll();
        list.add(Widgets.txList(l));
        list.revalidate();
        list.repaint();
    }

    private void export() {
        AccountInfo a = shell.session.account;
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("releve_" + a.accountNumber + "_" + cur() + "_" + LocalDate.now() + ".csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        try (PrintWriter w = new PrintWriter(f, StandardCharsets.UTF_8.name())) {
            w.print('﻿'); // BOM : Excel lit correctement les accents
            w.println(I18n.tr("Relevé du compte") + ";" + a.accountNumber);
            w.println(I18n.tr("Titulaire") + ";" + a.fullName());
            w.println(I18n.tr("Date d'édition") + ";" + LocalDate.now().format(Format.DATE));
            w.println(I18n.tr("Devise") + ";" + cur());
            w.println(I18n.tr("Période") + ";" + I18n.tr(periodLabel()));
            w.println(I18n.tr("Solde") + ";" + String.format("%.2f", a.balance(cur())).replace('.', ','));
            w.println();
            w.println(I18n.tr("Date;Type;Libellé;Contrepartie;Montant;Solde après"));
            for (Transaction t : filtered()) {
                w.println(t.date.format(Format.DATE_TIME) + ";" + I18n.tr(t.type.label) + ";" + I18n.tr(t.label).replace(';', ',') + ";"
                        + (t.counterparty == null ? "" : t.counterpartyName + " (" + t.counterparty + ")") + ";"
                        + String.format("%.2f", t.amount).replace('.', ',') + ";"
                        + String.format("%.2f", t.balanceAfter).replace('.', ','));
            }
            shell.ok("Relevé exporté : " + f.getName());
        } catch (Exception e) {
            shell.fail("Export impossible : " + e.getMessage());
        }
    }

    /** Relevé PDF généré localement (aucune bibliothèque externe), pour la devise et la période affichées. */
    private void exportPdf() {
        AccountInfo a = shell.session.account;
        String suffix = period.getSelected() == 0 ? "complet" : from().toString().substring(0, 7);
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("releve_" + a.accountNumber + "_" + cur() + "_" + suffix + ".pdf"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase().endsWith(".pdf")) f = new File(f.getParentFile(), f.getName() + ".pdf");
        try {
            // le PDF est en français ou en anglais : en arabe, le mois est écrit en français
            String label = I18n.rtl() ? (period.getSelected() == 0 ? "depuis l'ouverture"
                    : from().format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.FRENCH))) : periodLabel();
            Files.write(f.toPath(), StatementPdf.build(a, all, cur(), from(), to(), label));
            shell.ok("Relevé PDF enregistré : " + f.getName());
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                File file = f;
                new Thread(() -> { try { Desktop.getDesktop().open(file); } catch (Exception ignored) { } }).start();
            }
        } catch (Exception e) {
            shell.fail("Export impossible : " + e.getMessage());
        }
    }
}
