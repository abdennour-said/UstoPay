package com.ebanking.client;

import com.ebanking.common.BankService;
import com.ebanking.common.Format;
import com.ebanking.common.Notification;
import com.ebanking.common.Transaction;
import com.ebanking.common.WithdrawalRequest;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Versement / Retrait (fonctionnalité 3), avec aperçu du nouveau solde pendant la saisie.
 * Un retrait de plus de 100 000 DA devient une demande validée par le banquier.
 */
class CashPage extends JPanel {

    private final JPanel requests = Stack.v(0);
    private final JComponent requestsCard;

    CashPage(ClientShell shell, int mode) {
        super(new BorderLayout());
        setOpaque(false);
        Session s = shell.session;

        Segmented kind = new Segmented(mode, "Versement", "Retrait");
        kind.setPreferredSize(new Dimension(260, 34));
        Field amount = new Field("Montant", "0,00").suffix("DA");
        Field label = new Field("Libellé (facultatif)", "Ex. : épargne du mois");
        JLabel preview = UI.label(" ", 14, Theme.MEDIUM, Theme.SECONDARY);
        Button go = Button.primary(mode == 0 ? "Verser" : "Retirer");

        JPanel chips = Stack.h(8);
        for (int v : new int[] {1_000, 5_000, 10_000, 50_000}) {
            Button c = new Button(Format.number(v).replace(",00", "") + " DA", null, Button.Style.SECONDARY, true);
            c.onClick(() -> { amount.setText(String.valueOf(v)); amount.focus(); });
            chips.add(c);
        }

        Runnable update = () -> {
            boolean withdraw = kind.getSelected() == 1;
            double v = Format.parseAmount(amount.text());
            boolean large = withdraw && !Double.isNaN(v) && v > BankService.LARGE_WITHDRAWAL;
            go.setText(large ? "Demander la validation" : withdraw ? "Retirer" : "Demander le versement");
            double bal = s.account.balance;
            if (amount.text().isEmpty()) {
                preview.setText("Solde actuel : " + Format.money(bal));
                preview.setForeground(Theme.SECONDARY);
            } else if (Double.isNaN(v) || v <= 0) {
                preview.setText("Saisissez un montant valide (deux décimales max).");
                preview.setForeground(Theme.RED_TEXT);
            } else if (withdraw && v > bal) {
                preview.setText("Solde insuffisant : " + Format.money(bal) + " disponibles.");
                preview.setForeground(Theme.RED_TEXT);
            } else if (!withdraw) {
                preview.setText("Remettez l'argent au guichet : votre compte sera crédité dès que votre conseiller l'aura reçu.");
                preview.setForeground(Theme.ORANGE_TEXT);
            } else if (large) {
                preview.setText("Au-delà de " + Format.money(BankService.LARGE_WITHDRAWAL) + ", le retrait est validé par votre conseiller.");
                preview.setForeground(Theme.ORANGE_TEXT);
            } else {
                preview.setText("Nouveau solde : " + Format.money(withdraw ? bal - v : bal + v));
                preview.setForeground(Theme.LABEL);
            }
        };
        kind.onChange(i -> update.run());
        amount.onChange(update);
        s.onAccount(a -> update.run());
        update.run();

        Runnable submit = () -> {
            double v = Format.parseAmount(amount.text());
            if (Double.isNaN(v) || v <= 0) { amount.setError("Montant invalide."); amount.focus(); return; }
            boolean withdraw = kind.getSelected() == 1;
            if (s.account.frozen()) { shell.fail("Compte bloqué : opération impossible."); return; }
            String lbl = label.text();
            if (withdraw && v > BankService.LARGE_WITHDRAWAL) {
                Sheet.confirmWithPassword(this, Icons.OUT, Theme.ORANGE, "Demande de retrait",
                        "Retrait de " + Format.money(v) + " : au-delà de " + Format.money(BankService.LARGE_WITHDRAWAL)
                                + ", la demande est envoyée à votre conseiller pour validation.",
                        "Envoyer la demande", false, pw -> s.bank().requestWithdrawal(s.token, pw, v, lbl), w -> {
                    amount.setText("");
                    label.setText("");
                    shell.ok("Demande de retrait envoyée à votre conseiller");
                    loadRequests(shell);
                }, shell::fail);
                return;
            }
            if (!withdraw) {
                // Un versement n'est jamais immédiat : la banque doit d'abord recevoir l'argent au guichet.
                Sheet.confirmWithPassword(this, Icons.IN, Theme.GREEN_TEXT, "Demande de versement",
                        "Versement de " + Format.money(v) + (lbl.isEmpty() ? "" : " — « " + lbl + " »") + ".\n"
                                + "Remettez cette somme au guichet : votre compte sera crédité dès que votre conseiller l'aura reçue.",
                        "Envoyer la demande", false, pw -> s.bank().deposit(s.token, pw, v, lbl), w -> {
                    amount.setText("");
                    label.setText("");
                    shell.ok("Demande de versement envoyée : remettez l'argent au guichet");
                    loadRequests(shell);
                }, shell::fail);
                return;
            }
            Sheet.confirmWithPassword(this, Icons.OUT, Theme.ACCENT,
                    withdraw ? "Confirmer le retrait" : "Confirmer le versement",
                    (withdraw ? "Retrait de " : "Versement de ") + Format.money(v) + (lbl.isEmpty() ? "" : " — « " + lbl + " »") + ".\n"
                            + "Nouveau solde : " + Format.money(withdraw ? s.account.balance - v : s.account.balance + v) + ".",
                    withdraw ? "Retirer " + Format.money(v) : "Verser " + Format.money(v), false,
                    pw -> s.bank().withdraw(s.token, pw, v, lbl),
                    (Transaction t) -> {
                        amount.setText("");
                        label.setText("");
                        shell.ok((withdraw ? "Retrait de " : "Versement de ") + Format.money(v) + " effectué");
                        s.refresh();
                    }, shell::fail);
        };
        go.onClick(submit);
        amount.onEnter(submit);

        JPanel kindRow = new JPanel(new BorderLayout());
        kindRow.setOpaque(false);
        kindRow.add(kind, BorderLayout.LINE_START);

        add(ClientShell.page(
                ClientShell.header("Versement / Retrait", "Annoncez un versement au guichet ou retirez de l'argent de votre compte.", null),
                kindRow,
                ClientShell.section(null, amount, chips, label, preview, go),
                requestsCard = ClientShell.section("Demandes soumises à validation", requests)));
        requestsCard.setVisible(false);
        s.onEvent(n -> { if (n.kind == Notification.Kind.WITHDRAWAL) loadRequests(shell); });
        loadRequests(shell);
        SwingUtilities.invokeLater(amount::focus);
    }

    private void loadRequests(ClientShell shell) {
        Session s = shell.session;
        UI.async(() -> s.bank().getMyWithdrawalRequests(s.token), l -> {
            requests.removeAll();
            List<JComponent> rows = new ArrayList<>();
            for (WithdrawalRequest w : l) {
                Color c = w.status == WithdrawalRequest.Status.APPROVED ? Theme.GREEN_TEXT
                        : w.status == WithdrawalRequest.Status.REJECTED ? Theme.RED_TEXT : Theme.ORANGE_TEXT;
                Icons icon = w.status == WithdrawalRequest.Status.APPROVED ? Icons.CHECK
                        : w.status == WithdrawalRequest.Status.REJECTED ? Icons.CLOSE : Icons.CALENDAR;
                String sub = "Demandé le " + w.date.format(Format.DATE_TIME) + " · " + w.label
                        + (w.decidedAt != null ? " · traité le " + w.decidedAt.format(Format.DATE_TIME) : "")
                        + (w.note != null && !w.note.isEmpty() ? " · « " + w.note + " »" : "");
                JPanel row = Stack.h(12, new UI.IconBadge(icon, c, 34),
                        Stack.flex(Stack.v(2, UI.label((w.deposit ? "Versement · " : "Retrait · ") + Format.money(w.amount), 15, Theme.SEMIBOLD, Theme.LABEL), UI.caption(sub))),
                        UI.label(w.status.label, 13, Theme.BOLD, c));
                row.setBorder(new EmptyBorder(8, 0, 8, 0));
                rows.add(row);
            }
            if (!rows.isEmpty()) requests.add(UI.separated(rows));
            requestsCard.setVisible(!rows.isEmpty());
            requests.revalidate();
            requests.repaint();
        }, shell::fail);
    }
}
