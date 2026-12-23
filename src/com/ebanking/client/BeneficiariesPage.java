package com.ebanking.client;

import com.ebanking.common.*;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Bénéficiaires enregistrés et virements permanents (exécutés chaque mois par le serveur). */
class BeneficiariesPage extends JPanel {

    private static final int[] OCCURRENCES = {0, 3, 6, 12};

    private final ClientShell shell;
    private final Session s;
    private final JPanel list = Stack.v(0, UI.empty(Icons.STAR, "Chargement…"));
    private final JPanel orders = Stack.v(0, UI.empty(Icons.REPEAT, "Chargement…"));
    private final JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
    private AccountLookup orderTo;

    BeneficiariesPage(ClientShell shell) {
        super(new BorderLayout());
        this.shell = shell;
        this.s = shell.session;
        setOpaque(false);
        chips.setOpaque(false);

        // ---- ajout d'un bénéficiaire
        AccountLookup add = new AccountLookup(s, "Numéro de compte", "Saisissez le numéro du compte à enregistrer.");
        Field nick = new Field("Nom du bénéficiaire (facultatif)", "Ex. : Loyer, Maman, Sara");
        Button save = Button.secondary("Enregistrer le bénéficiaire");
        save.onClick(() -> {
            String acc = add.account();
            if (acc == null) { add.field.setError("Numéro non vérifié."); add.field.focus(); return; }
            save.setBusy(true);
            UI.async(() -> s.bank().addBeneficiary(s.token, acc, nick.text()), b -> {
                save.setBusy(false);
                add.clear();
                nick.setText("");
                shell.ok(b.display() + " ajouté à vos bénéficiaires");
                load();
            }, msg -> { save.setBusy(false); shell.fail(msg); });
        });

        // ---- virement permanent
        orderTo = new AccountLookup(s, "Compte bénéficiaire", "Choisissez un bénéficiaire ci-dessus ou saisissez un numéro.");
        Field amount = new Field("Montant mensuel", "0,00").suffix("DA");
        Field label = new Field("Motif", "Ex. : loyer");
        Segmented start = new Segmented(0, "Aujourd'hui", "Le 1er du mois prochain");
        Segmented count = new Segmented(0, "Sans limite", "3 mois", "6 mois", "12 mois");
        Button program = Button.primary("Programmer le virement");
        program.onClick(() -> {
            String acc = orderTo.account();
            double v = Format.parseAmount(amount.text());
            if (acc == null) { orderTo.field.setError("Bénéficiaire non vérifié."); orderTo.field.focus(); return; }
            if (Double.isNaN(v) || v <= 0) { amount.setError("Montant invalide."); amount.focus(); return; }
            LocalDate first = start.getSelected() == 0 ? LocalDate.now() : LocalDate.now().withDayOfMonth(1).plusMonths(1);
            int n = OCCURRENCES[count.getSelected()];
            String who = orderTo.holder();
            Sheet.confirmWithPassword(this, Icons.REPEAT, Theme.ACCENT, "Programmer un virement permanent",
                    Format.money(v) + " chaque mois vers " + who + " (compte " + Format.account(acc) + ").\n"
                            + "Première exécution : " + first.format(Format.DATE)
                            + (first.equals(LocalDate.now()) ? " (immédiatement)" : "") + ".\n"
                            + (n == 0 ? "Sans limite de durée, annulable à tout moment." : n + " virements au total."),
                    "Programmer", false, pw -> s.bank().createStandingOrder(s.token, pw, acc, v, label.text(), first, n), o -> {
                            program.setBusy(false);
                            amount.setText("");
                            label.setText("");
                            shell.ok("Virement permanent programmé · " + o.lastResultOr("prochain le " + o.nextDate.format(Format.DATE)));
                            s.refresh();
                            loadOrders();
                        }, msg -> shell.fail(msg));
        });

        JPanel startRow = left(start), countRow = left(count);

        add(ClientShell.page(
                ClientShell.header("Bénéficiaires", "Vos bénéficiaires et vos virements mensuels automatiques.", null),
                ClientShell.section("Mes bénéficiaires", list),
                ClientShell.section("Ajouter un bénéficiaire", add.field, add.status, nick, save),
                ClientShell.section("Virements permanents", orders),
                ClientShell.section("Nouveau virement permanent", chips, orderTo.field, orderTo.status,
                        Stack.cols(2, 12, amount, label),
                        Stack.v(6, UI.caption("Première exécution"), startRow),
                        Stack.v(6, UI.caption("Durée"), countRow),
                        program,
                        UI.caption("Le serveur exécute les virements permanents automatiquement chaque mois, à la date prévue."))));

        s.onEvent(n -> { if (n.kind == Notification.Kind.STANDING_ORDER) loadOrders(); });
        load();
        loadOrders();
    }

    private static JPanel left(JComponent c) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(c, BorderLayout.LINE_START);
        return p;
    }

    private void load() {
        UI.async(() -> s.bank().getBeneficiaries(s.token), this::render, shell::fail);
    }

    private void render(List<Beneficiary> l) {
        list.removeAll();
        chips.removeAll();
        if (l.isEmpty()) {
            list.add(UI.empty(Icons.STAR, "Aucun bénéficiaire enregistré"));
            chips.add(UI.caption("Astuce : enregistrez un bénéficiaire pour le choisir ici en un clic."));
        }
        List<JComponent> rows = new ArrayList<>();
        for (Beneficiary b : l) {
            Button send = new Button("Virer", Icons.TRANSFER, Button.Style.SECONDARY, true).onClick(() -> shell.goTransfer(b.accountNumber));
            Button del = new Button(null, Icons.TRASH, Button.Style.GHOST, true);
            del.setToolTipText("Supprimer");
            del.onClick(() -> Sheet.confirm(this, Icons.TRASH, Theme.RED, "Supprimer " + b.display() + " ?",
                    "Le bénéficiaire sera retiré de votre liste. Les virements permanents déjà programmés ne sont pas annulés.",
                    "Supprimer", true, () -> UI.async(() -> { s.bank().removeBeneficiary(s.token, b.id); return null; },
                            x -> { shell.ok(b.display() + " supprimé"); load(); }, shell::fail)));
            String sub = (b.nickname == null || b.nickname.isEmpty() ? "" : b.holderName + " · ") + Format.account(b.accountNumber);
            JPanel row = Stack.h(12, new UI.IconBadge(Icons.STAR, Theme.ORANGE, 34),
                    Stack.flex(Stack.v(2, UI.label(b.display(), 15, Theme.SEMIBOLD, Theme.LABEL), UI.caption(sub))), send, del);
            row.setBorder(new EmptyBorder(8, 0, 8, 0));
            rows.add(row);
            if (chips.getComponentCount() < 6) chips.add(new Button(b.display(), Icons.STAR, Button.Style.SECONDARY, true).onClick(() -> orderTo.set(b.accountNumber)));
        }
        if (!rows.isEmpty()) list.add(UI.separated(rows));
        list.revalidate();
        list.repaint();
        chips.revalidate();
        chips.repaint();
    }

    private void loadOrders() {
        UI.async(() -> s.bank().getStandingOrders(s.token), l -> {
            orders.removeAll();
            if (l.isEmpty()) orders.add(UI.empty(Icons.REPEAT, "Aucun virement permanent"));
            List<JComponent> rows = new ArrayList<>();
            for (StandingOrder o : l) {
                JLabel title = UI.label(o.label + " → " + o.toName, 15, Theme.SEMIBOLD, o.active ? Theme.LABEL : Theme.SECONDARY);
                JLabel sub = UI.caption(Format.money(o.amount) + " par mois · "
                        + (o.active ? "prochain le " + o.nextDate.format(Format.DATE) + " · " : "") + o.remainingText());
                JPanel text = Stack.v(2, title, sub);
                if (o.lastResult != null) {
                    boolean failed = o.lastResult.startsWith("Échec");
                    text.add(UI.label(o.lastResult, 12, Theme.REGULAR, failed ? Theme.RED_TEXT : Theme.TERTIARY));
                }
                JPanel row = Stack.h(12, new UI.IconBadge(Icons.REPEAT, o.active ? Theme.ACCENT : Theme.TERTIARY, 34), Stack.flex(text));
                if (o.active) {
                    Button cancel = new Button("Annuler", null, Button.Style.PLAIN, true);
                    cancel.onClick(() -> Sheet.confirm(this, Icons.REPEAT, Theme.RED, "Annuler ce virement permanent ?",
                            o.label + " : " + Format.money(o.amount) + " par mois vers " + o.toName
                                    + ".\nLes virements déjà exécutés ne sont pas remboursés.",
                            "Arrêter les virements", true, () -> UI.async(() -> { s.bank().cancelStandingOrder(s.token, o.id); return null; },
                                    x -> { shell.ok("Virement permanent annulé"); loadOrders(); }, shell::fail)));
                    row.add(cancel);
                }
                row.setBorder(new EmptyBorder(8, 0, 8, 0));
                rows.add(row);
            }
            if (!rows.isEmpty()) orders.add(UI.separated(rows));
            orders.revalidate();
            orders.repaint();
        }, shell::fail);
    }
}
