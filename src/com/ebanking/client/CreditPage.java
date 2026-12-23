package com.ebanking.client;

import com.ebanking.common.CreditRequest;
import com.ebanking.common.Format;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Demande de crédit bancaire (fonctionnalité 6).
 * La simulation est recalculée par le serveur pendant la saisie : âge du client à la date de la demande
 * et mensualités limitées à 30 % du salaire.
 */
class CreditPage extends JPanel {

    private static final int[] DURATIONS = {12, 24, 36, 60, 120, 240};

    private final ClientShell shell;
    private final Session s;
    private CreditRequest last;
    private final Timer debounce;
    private final JPanel history = Stack.v(0);
    private final JLabel hint = UI.caption("Les mensualités sont prélevées automatiquement chaque mois par le serveur, à la date anniversaire du crédit.");

    CreditPage(ClientShell shell) {
        super(new BorderLayout());
        this.shell = shell;
        this.s = shell.session;
        setOpaque(false);

        Field amount = new Field("Montant souhaité", "500 000").suffix("DA");
        Segmented duration = new Segmented(2, "1 an", "2 ans", "3 ans", "5 ans", "10 ans", "20 ans");

        JLabel monthly = UI.label("—", 30, Theme.BOLD, Theme.LABEL);
        JLabel rate = UI.label("0 % · Qard Hassan", 15, Theme.SEMIBOLD, Theme.GREEN_TEXT);
        JLabel cost = UI.label("—", 15, Theme.SEMIBOLD, Theme.LABEL);
        JLabel max = UI.label("—", 15, Theme.SEMIBOLD, Theme.LABEL);
        Widgets.Meter meter = new Widgets.Meter();
        JLabel ratio = UI.caption(" ");
        UI.IconBadge statusIcon = new UI.IconBadge(Icons.PERCENT, Theme.TERTIARY, 30);
        UI.TextBlock status = new UI.TextBlock("Saisissez un montant pour lancer la simulation.", 14, Theme.MEDIUM, Theme.SECONDARY);
        Button ask = Button.primary("Demander ce crédit");
        ask.setEnabled(false);

        int age = s.account.age();
        double salary = s.account.monthlySalary;
        JComponent profile = Stack.cols(3, 12,
                fact("Votre âge", age + " ans"),
                fact("Salaire mensuel", Format.money(salary)),
                fact("Plafond mensualités (30 %)", Format.money(salary * 0.3)));

        debounce = new Timer(220, e -> {
            double v = Format.parseAmount(amount.text());
            int months = DURATIONS[duration.getSelected()];
            if (Double.isNaN(v) || v <= 0) {
                last = null;
                ask.setEnabled(false);
                monthly.setText("—");
                statusIcon.set(Icons.PERCENT, Theme.TERTIARY);
                status.setText(amount.text().isEmpty() ? "Saisissez un montant pour lancer la simulation." : "Montant invalide.");
                status.setForeground(Theme.SECONDARY);
                meter.set(0, 0, 0.3, 0.5);
                return;
            }
            UI.async(() -> s.bank().simulateCredit(s.token, v, months), c -> {
                last = c;
                monthly.setText(Format.money(c.monthlyPayment));
                cost.setText(Format.money(c.amount)); // sans intérêts : on rembourse exactement le montant emprunté
                max.setText(Format.money(Math.floor(c.maxAmount)));
                if (c.salary > 0) {
                    meter.set(c.existingPayments / c.salary, c.monthlyPayment / c.salary, 0.3, 0.5);
                    ratio.setText("Mensualités : " + String.format("%.1f", c.debtRatio() * 100).replace('.', ',')
                            + " % du salaire" + (c.existingPayments > 0 ? " (dont crédits en cours : " + Format.money(c.existingPayments) + ")" : ""));
                } else {
                    meter.set(0, 0, 0.3, 0.5);
                    ratio.setText("Aucun salaire déclaré.");
                }
                boolean ok = c.status == CreditRequest.Status.PREVIEW;
                statusIcon.set(ok ? Icons.CHECK : Icons.ALERT, ok ? Theme.GREEN_TEXT : Theme.RED);
                status.setText(ok ? "Éligible. " + c.reason : c.reason);
                status.setForeground(ok ? Theme.GREEN_TEXT : Theme.RED_TEXT);
                ask.setEnabled(ok);
            }, msg -> {
                last = null;
                ask.setEnabled(false);
                statusIcon.set(Icons.ALERT, Theme.RED);
                status.setText(msg);
                status.setForeground(Theme.RED_TEXT);
            });
        });
        debounce.setRepeats(false);
        amount.onChange(debounce::restart);
        duration.onChange(i -> debounce.restart());

        ask.onClick(() -> {
            CreditRequest c = last;
            if (c == null) return;
            Sheet.confirmWithPassword(this, Icons.PERCENT, Theme.ACCENT, "Confirmer la demande",
                    "Financement Qard Hassan de " + Format.money(c.amount) + " sur " + c.months + " mois, sans intérêts.\n"
                            + "Mensualité : " + Format.money(c.monthlyPayment) + " · Total à rembourser : " + Format.money(c.amount) + ".\n\n"
                            + "Si la demande est acceptée, le montant est versé immédiatement sur votre compte.",
                    "Envoyer la demande", false, pw -> s.bank().requestCredit(s.token, pw, c.amount, c.months), r -> {
                            ask.setBusy(false);
                            if (r.status == CreditRequest.Status.ACCEPTED) {
                                shell.ok("Crédit accordé : " + Format.money(r.amount) + " versés sur votre compte");
                                amount.setText("");
                                s.refresh();
                            } else {
                                shell.fail("Demande refusée : " + r.reason);
                            }
                            loadHistory();
                        }, msg -> shell.fail(msg));
        });

        JPanel durationRow = new JPanel(new BorderLayout());
        durationRow.setOpaque(false);
        durationRow.add(duration, BorderLayout.LINE_START);

        JComponent sim = ClientShell.section("Simulation",
                Stack.v(2, UI.caption("Mensualité"), monthly),
                Stack.cols(3, 12, Stack.v(2, UI.caption("Intérêts"), rate), Stack.v(2, UI.caption("Total à rembourser"), cost),
                        Stack.v(2, UI.caption("Montant maximum"), max)),
                meter, ratio, UI.separator(), Stack.h(10, statusIcon, Stack.flex(status)), ask);

        add(ClientShell.page(
                ClientShell.header("Crédit", "Financement islamique sans intérêts (Qard Hassan), réponse immédiate.", null),
                profile,
                ClientShell.section("Votre projet", amount, Stack.v(6, UI.caption("Durée"), durationRow)),
                sim,
                ClientShell.section("Mes crédits et demandes", history, hint),
                UI.caption("Règles : client âgé d'au moins 18 ans, crédit remboursé avant 70 ans, total des mensualités ≤ 30 % du salaire. "
                        + "Qard Hassan : aucun intérêt, vous remboursez exactement le montant emprunté.")));
        hint.setVisible(false);
        s.onEvent(n -> { if (n.kind == com.ebanking.common.Notification.Kind.INSTALLMENT) loadHistory(); });
        loadHistory();
        SwingUtilities.invokeLater(amount::focus);
    }

    private static JComponent fact(String k, String v) {
        UI.Card c = new UI.Card(14, 4);
        c.add(UI.caption(k));
        c.add(UI.label(v, 17, Theme.BOLD, Theme.LABEL));
        return c;
    }

    private void loadHistory() {
        UI.async(() -> s.bank().getMyCredits(s.token), list -> {
            history.removeAll();
            if (list.isEmpty()) history.add(UI.empty(Icons.PERCENT, "Aucune demande de crédit"));
            else history.add(UI.separated(rows(list)));
            hint.setVisible(!list.isEmpty());
            history.revalidate();
            history.repaint();
        }, shell::fail);
    }

    private List<JComponent> rows(List<CreditRequest> list) {
        List<JComponent> rows = new ArrayList<>();
        for (CreditRequest c : list) {
            boolean ok = c.status == CreditRequest.Status.ACCEPTED;
            UI.IconBadge b = new UI.IconBadge(ok ? Icons.CHECK : Icons.CLOSE, ok ? Theme.GREEN_TEXT : Theme.RED, 34);
            JLabel title = UI.label("Crédit n°" + c.id + " · " + Format.money(c.amount) + " · " + c.months + " mois", 15, Theme.SEMIBOLD, Theme.LABEL);
            JLabel sub = UI.caption(c.date.format(Format.DATE_TIME) + " · " + c.ageAtRequest + " ans · salaire " + Format.money(c.salary)
                    + (ok ? " · mensualité " + Format.money(c.monthlyPayment) : ""));
            JPanel text = Stack.v(2, title, sub);
            String state;
            Color stateColor;
            if (!ok) {
                text.add(new UI.TextBlock(c.reason, 13, Theme.REGULAR, Theme.RED_TEXT));
                state = "Refusé";
                stateColor = Theme.RED_TEXT;
            } else {
                Widgets.Meter progress = new Widgets.Meter();
                double done = c.closed ? 1 : 1 - c.remainingPrincipal / c.amount;
                progress.setProgress(done);
                text.add(progress);
                text.add(UI.label(c.closed
                        ? "Remboursé" + (c.paidInstallments < c.months ? " par anticipation" : "") + (c.closedAt != null ? " le " + c.closedAt.format(Format.DATE) : "")
                        : c.paidInstallments + "/" + c.months + " échéances payées · capital restant dû " + Format.money(c.remainingPrincipal)
                                + " · prochaine échéance le " + c.date.toLocalDate().plusMonths(c.paidInstallments + 1).format(Format.DATE),
                        13, Theme.REGULAR, Theme.SECONDARY));
                Button sched = new Button("Échéancier", Icons.CALENDAR, Button.Style.SECONDARY, true);
                sched.onClick(() -> UI.async(() -> s.bank().getSchedule(s.token, c.id),
                        l -> Widgets.showSchedule(this, c, l), shell::fail));
                JPanel actions = Stack.h(8, sched);
                if (c.isRunning()) {
                    Button repay = new Button("Rembourser par anticipation", null, Button.Style.PLAIN, true);
                    repay.onClick(() -> earlyRepay(c, repay));
                    actions.add(repay);
                }
                JPanel actionsRow = new JPanel(new BorderLayout());
                actionsRow.setOpaque(false);
                actionsRow.add(actions, BorderLayout.LINE_START);
                text.add(actionsRow);
                state = c.closed ? "Remboursé" : "En cours";
                stateColor = c.closed ? Theme.SECONDARY : Theme.GREEN_TEXT;
            }
            JLabel stateL = UI.label(state, 13, Theme.BOLD, stateColor);
            JPanel row = Stack.h(12, b, Stack.flex(text), stateL);
            row.setBorder(new EmptyBorder(10, 0, 10, 0));
            rows.add(row);
        }
        return rows;
    }

    private void earlyRepay(CreditRequest c, Button btn) {
        Sheet.confirmWithPassword(this, Icons.PERCENT, Theme.ACCENT, "Remboursement anticipé",
                "Crédit n°" + c.id + " : le capital restant dû, " + Format.money(c.remainingPrincipal)
                        + ", sera débité de votre compte (solde actuel : " + Format.money(s.account.balance) + ").\n\n"
                        + "Les échéances restantes sont annulées.",
                "Rembourser " + Format.money(c.remainingPrincipal), false, pw -> s.bank().repayEarly(s.token, pw, c.id), r -> {
                        btn.setBusy(false);
                        shell.ok("Crédit n°" + r.id + " entièrement remboursé");
                        s.refresh();
                        loadHistory();
                    }, msg -> shell.fail(msg));
    }
}
