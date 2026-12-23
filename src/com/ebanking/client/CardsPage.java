package com.ebanking.client;

import com.ebanking.common.*;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;
import com.ebanking.ui.Switch;
import com.ebanking.ui.Spring;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Cartes bancaires, présentées comme un portefeuille : carrousel des cartes, actions rapides
 * (bloquer, plafonds, détails, opposition) et réglages instantanés. La demande d'une carte
 * se fait dans le même style : onglets des gammes, grande carte, avantages et un seul bouton.
 */
class CardsPage extends JPanel {

    private final ClientShell shell;
    private final Session s;
    private final JPanel body = Stack.v(20, UI.empty(Icons.CREDIT, "Chargement…"));
    private List<Card> cards = new ArrayList<>();
    private int current;
    /** Données complètes des cartes affichées (après mot de passe), en mémoire seulement. */
    private final java.util.Map<Long, CardDetails> details = new java.util.HashMap<>();
    /** Les données se masquent toutes seules après une minute. */
    private final Timer autoHide = new Timer(60_000, e -> hideDetails());
    private CardCarousel carousel;
    private Runnable refreshDetail = () -> { };

    CardsPage(ClientShell shell) {
        super(new BorderLayout());
        this.shell = shell;
        this.s = shell.session;
        setOpaque(false);

        Button request = new Button("Nouvelle carte", Icons.PLUS, Button.Style.SECONDARY, true);
        request.onClick(this::openRequest);
        add(ClientShell.page(
                ClientShell.header("Mes cartes", "Demandez une carte et gérez vos cartes en toute sécurité.", request),
                body));
        s.onEvent(n -> { if (n.kind == Notification.Kind.CARD) load(); });
        autoHide.setRepeats(false);
        load();
    }

    /** En quittant la page, les données sensibles sont effacées de la mémoire. */
    @Override public void removeNotify() {
        autoHide.stop();
        details.clear();
        super.removeNotify();
    }

    private void load() {
        UI.async(() -> s.bank().getMyCards(s.token), l -> { cards = l; render(); }, shell::fail);
    }

    private void render() {
        body.removeAll();
        List<Card> wallet = new ArrayList<>(), history = new ArrayList<>();
        for (Card c : cards) if (c.held()) wallet.add(c);
        for (Card c : cards) if (c.status == Card.Status.PENDING) wallet.add(c);
        for (Card c : cards) if (!c.held() && c.status != Card.Status.PENDING) history.add(c);

        if (wallet.isEmpty()) {
            body.add(ClientShell.section(null, applyView(null)));
        } else {
            JPanel hero = Stack.v(18);
            JPanel below = Stack.v(20);
            CardCarousel car = new CardCarousel(340);
            carousel = car;
            for (Card c : wallet) car.add((g, x, y, w, h) -> paintCard(g, c, s.account.fullName(), x, y, w, h), (g, x, y, w, h) -> {
                CardDetails d = details.get(c.id);
                if (d == null) paintCard(g, c, s.account.fullName(), x, y, w, h);
                else BankCard.paintBack(g, BankCard.of(c.tier), x, y, w, h, d.number, d.validThru, d.cvv, d.holder);
            });
            car.onCardClick(() -> { Card c = wallet.get(car.index()); if (c.held()) toggleDetails(c); });
            hero.add(car);
            JPanel detail = Stack.v(18);
            hero.add(detail);
            IntConsumer fill = i -> {
                current = i;
                Card c = wallet.get(i);
                detail.removeAll();
                detail.add(cardHeader(c));
                if (c.held()) detail.add(revealBar(c));
                detail.add(c.status == Card.Status.PENDING ? pendingInfo(c) : actions(c));
                below.removeAll();
                if (c.held()) below.add(settings(c));
                for (JComponent x : new JComponent[] {detail, below}) { x.revalidate(); x.repaint(); }
            };
            car.onChange(i -> { car.setFlipped(false); fill.accept(i); });
            int start = Math.min(current, wallet.size() - 1);
            car.select(start, false);
            fill.accept(start);
            refreshDetail = () -> fill.accept(car.index());
            body.add(ClientShell.section(null, hero));
            body.add(below);
        }
        if (!history.isEmpty()) body.add(historySection(history));
        body.revalidate();
        body.repaint();
    }

    // ------------------------------------------------------------------ portefeuille

    private JComponent cardHeader(Card c) {
        Color tint = c.status == Card.Status.ACTIVE ? Theme.GREEN_TEXT
                : c.status == Card.Status.PENDING ? Theme.ORANGE_TEXT : Theme.RED_TEXT;
        String sub = c.status == Card.Status.PENDING
                ? I18n.f("Demandée le {0}", c.requestedAt.format(Format.DATE_TIME))
                : I18n.f("{0} · expire fin {1}", last4(c), c.expiryText());
        return Stack.v(6,
                centered(Stack.h(10, UI.label(I18n.f("Carte {0}", c.tier.label), 21, Theme.BOLD, Theme.LABEL), pill(c.status.label, tint))),
                centered(UI.caption(sub)));
    }

    private JComponent actions(Card c) {
        boolean blocked = c.status == Card.Status.BLOCKED;
        Action lock = new Action(Icons.LOCK, blocked ? "Débloquer" : "Bloquer", Theme.ACCENT, null);
        lock.setEnabled(!(blocked && c.blockedByBank));
        lock.run = () -> UI.async(() -> { s.bank().setCardBlocked(s.token, c.id, !blocked); return null; }, x -> {
            shell.ok(blocked ? "Carte débloquée" : "Carte bloquée temporairement");
            load();
        }, shell::fail);
        Action limits = new Action(Icons.GEAR, "Plafonds", Theme.ACCENT, () -> limitsSheet(c));
        limits.setEnabled(!c.blockedByBank);
        Action info = new Action(Icons.CREDIT, "Détails", Theme.ACCENT, () -> detailsSheet(c));
        Action lost = new Action(Icons.ALERT, "Opposition", Theme.RED, () -> Sheet.confirm(this, Icons.ALERT, Theme.RED, "Faire opposition",
                "En cas de perte ou de vol, la carte est annulée définitivement. Vous pourrez demander une nouvelle carte.",
                "Faire opposition", true, () -> UI.async(() -> { s.bank().reportCardLost(s.token, c.id); return null; }, x -> {
                    shell.ok("Opposition enregistrée : la carte est annulée");
                    current = 0;
                    load();
                }, shell::fail)));
        JPanel v = Stack.v(14, centered(Stack.h(22, lock, limits, info, lost)));
        if (blocked) {
            String why = c.blockedByBank
                    ? (c.note == null || c.note.isEmpty() ? I18n.tr("Bloquée par votre conseiller.")
                    : I18n.f("Bloquée par votre conseiller (motif : {0}).", c.note))
                    : I18n.tr("Vous avez bloqué cette carte : les paiements et retraits sont refusés.");
            v.add(centered(new UI.TextBlock(why, 13, Theme.MEDIUM, Theme.RED_TEXT).maxWidth(460)), 0);
        }
        return v;
    }

    private JComponent pendingInfo(Card c) {
        return Stack.v(8,
                centered(new UI.TextBlock("Votre conseiller examine la demande : vous serez prévenu dès sa décision.",
                        14, Theme.REGULAR, Theme.SECONDARY).maxWidth(460)),
                centered(UI.caption(I18n.f("Cotisation annuelle débitée à l'acceptation : {0}", Format.money(c.tier.annualFee)))));
    }

    /** Réglages appliqués immédiatement, comme dans une application mobile. */
    private JComponent settings(Card c) {
        boolean editable = !c.blockedByBank;
        Switch online = new Switch(c.onlinePayments), nfc = new Switch(c.contactless);
        boolean[] busy = {false};
        Runnable save = () -> {
            if (busy[0]) return;
            busy[0] = true;
            boolean o = online.isOn(), n = nfc.isOn();
            UI.async(() -> { s.bank().setCardSettings(s.token, c.id, c.paymentLimit, c.withdrawalLimit, o, n); return null; }, x -> {
                busy[0] = false;
                c.onlinePayments = o;
                c.contactless = n;
                shell.ok("Réglages de la carte enregistrés");
            }, m -> {
                busy[0] = false;
                online.setOn(c.onlinePayments);
                nfc.setOn(c.contactless);
                shell.fail(m);
            });
        };
        online.onChange(v -> save.run());
        nfc.onChange(v -> save.run());
        online.setEnabled(editable);
        nfc.setEnabled(editable);
        List<JComponent> rows = new ArrayList<>();
        rows.add(switchRow(Icons.GLOBE, "Paiements en ligne", "Achats sur internet", online));
        rows.add(switchRow(Icons.CREDIT, "Paiement sans contact", "Paiement en approchant la carte du terminal", nfc));
        rows.add(linkRow(Icons.OUT, "Plafond de paiement", I18n.f("{0} / mois", Format.money(c.paymentLimit)), editable ? () -> limitsSheet(c) : null));
        rows.add(linkRow(Icons.WALLET, "Plafond de retrait", I18n.f("{0} / mois", Format.money(c.withdrawalLimit)), editable ? () -> limitsSheet(c) : null));
        return ClientShell.section("Réglages de la carte", UI.separated(rows));
    }

    private static JComponent switchRow(Icons icon, String title, String sub, Switch sw) {
        JPanel text = Stack.v(2, UI.label(title, 14, Theme.MEDIUM, Theme.LABEL), UI.caption(sub));
        JPanel row = Stack.h(12, new UI.IconBadge(icon, Theme.ACCENT, 34), Stack.flex(text), sw);
        row.setBorder(new EmptyBorder(8, 0, 8, 0));
        return row;
    }

    private static JComponent linkRow(Icons icon, String title, String value, Runnable onClick) {
        JComponent chevron = new JComponent() {
            { setPreferredSize(new Dimension(16, 16)); }
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.hq(g0);
                g.setColor(Theme.TERTIARY);
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int cx = getWidth() / 2, cy = getHeight() / 2, d = I18n.rtl() ? -1 : 1;
                g.drawLine(cx - 2 * d, cy - 5, cx + 3 * d, cy);
                g.drawLine(cx + 3 * d, cy, cx - 2 * d, cy + 5);
                g.dispose();
            }
        };
        JPanel row = Stack.h(12, new UI.IconBadge(icon, Theme.ACCENT, 34),
                Stack.flex(UI.label(title, 14, Theme.MEDIUM, Theme.LABEL)),
                UI.label(value, 14, Theme.SEMIBOLD, Theme.SECONDARY), chevron);
        row.setBorder(new EmptyBorder(10, 0, 10, 0));
        chevron.setVisible(onClick != null);
        if (onClick != null) {
            row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            row.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) { onClick.run(); }
            });
        }
        return row;
    }

    /** Plafonds : réglette que l'on fait glisser, ou montant exact tapé au clavier. */
    private void limitsSheet(Card c) {
        RangeField pay = new RangeField("Plafond de paiement (par mois)", 1_000, c.tier.maxPayment, 1_000, c.paymentLimit);
        RangeField cash = new RangeField("Plafond de retrait (par mois)", 1_000, c.tier.maxWithdrawal, 1_000, c.withdrawalLimit);
        Button cancel = new Button("Annuler", Button.Style.GHOST);
        Button save = Button.primary("Enregistrer");
        JPanel content = Stack.v(18,
                Stack.h(14, new UI.IconBadge(Icons.GEAR, Theme.ACCENT, 44),
                        Stack.v(2, UI.label("Plafonds de la carte", 20, Theme.BOLD, Theme.LABEL),
                                UI.caption(I18n.f("Carte {0} · {1}", c.tier.label, last4(c))))),
                UI.caption("Faites glisser le curseur ou tapez le montant exact."),
                pay, cash, Stack.cols(2, 10, cancel, save));
        Sheet sheet = Sheet.open(this, content, 480);
        cancel.onClick(sheet::close);
        save.onClick(() -> {
            if (!pay.check() || !cash.check()) return;
            double p = pay.value(), w = cash.value();
            save.setBusy(true);
            UI.async(() -> { s.bank().setCardSettings(s.token, c.id, p, w, c.onlinePayments, c.contactless); return null; }, x -> {
                sheet.close();
                shell.ok("Réglages de la carte enregistrés");
                load();
            }, m -> { save.setBusy(false); shell.fail(m); });
        });
    }

    // ------------------------------------------------------------------ détails (numéro, validité, CVV)

    /** Bouton « œil » sous la carte : retourne la carte pour montrer ses données, ou la remet à l'endroit. */
    private JComponent revealBar(Card c) {
        boolean shown = carousel != null && carousel.isFlipped() && details.containsKey(c.id);
        Button eye = new Button(shown ? "Masquer les détails" : "Afficher les détails", shown ? Icons.EYE_OFF : Icons.EYE,
                Button.Style.SECONDARY, true);
        eye.onClick(() -> toggleDetails(c));
        if (!shown) return centered(eye);
        CardDetails d = details.get(c.id);
        Button copy = new Button("Copier le numéro", Icons.COPY, Button.Style.SECONDARY, true);
        copy.onClick(() -> {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(d.number.replace(" ", "")), null);
            shell.ok("Numéro de carte copié");
        });
        return Stack.v(8, centered(Stack.h(10, eye, copy)),
                centered(UI.caption("Les détails se masquent automatiquement après une minute.")));
    }

    private void toggleDetails(Card c) {
        if (carousel == null) return;
        if (carousel.isFlipped()) { hideDetails(); return; }
        if (details.containsKey(c.id)) { showDetails(); return; }
        Sheet.confirmWithPassword(this, Icons.EYE, Theme.ACCENT, "Afficher les détails de la carte",
                I18n.f("Carte {0} · {1}", c.tier.label, last4(c)) + "\n\n"
                        + I18n.tr("Pour votre sécurité, saisissez votre mot de passe pour voir le numéro complet, la date de validité et le cryptogramme (CVV)."),
                "Afficher", false, pw -> s.bank().revealCard(s.token, pw, c.id), d -> {
                    details.put(c.id, d);
                    showDetails();
                }, shell::fail);
    }

    private void showDetails() {
        carousel.setFlipped(true);
        autoHide.restart();
        refreshDetail.run();
    }

    private void hideDetails() {
        autoHide.stop();
        details.clear();
        if (carousel != null) {
            CardCarousel car = carousel;
            car.setFlipped(false);
            // une fois la carte retournée, l'image du verso (avec le numéro) est effacée de la mémoire
            Timer t = new Timer(700, e -> { if (!car.isFlipped()) car.dropBacks(); });
            t.setRepeats(false);
            t.start();
        }
        refreshDetail.run();
    }

    private void detailsSheet(Card c) {
        Button close = Button.primary("Fermer");
        List<JComponent> rows = new ArrayList<>();
        rows.add(UI.infoRow("Gamme", c.tier.label));
        rows.add(UI.infoRow("Numéro", last4(c)));
        rows.add(UI.infoRow("Titulaire", s.account.fullName()));
        rows.add(UI.infoRow("Expiration", c.expiryText()));
        rows.add(UI.infoRow("Cotisation annuelle", Format.money(c.tier.annualFee)));
        if (c.decidedAt != null) rows.add(UI.infoRow("Émise le", c.decidedAt.format(Format.DATE)));
        rows.add(UI.infoRow("Statut", I18n.tr(c.status.label)));
        JPanel content = Stack.v(14,
                Stack.h(14, new UI.IconBadge(Icons.CREDIT, Theme.ACCENT, 44),
                        Stack.v(2, UI.label(I18n.f("Carte {0}", c.tier.label), 20, Theme.BOLD, Theme.LABEL),
                                UI.caption("Pour voir le numéro complet et le CVV, utilisez « Afficher les détails »."))),
                UI.separated(rows), close);
        Sheet sheet = Sheet.open(this, content, 460);
        close.onClick(sheet::close);
    }

    private static String last4(Card c) {
        String m = c.maskedNumber == null ? "" : c.maskedNumber.trim();
        return m.length() >= 4 ? "•••• " + m.substring(m.length() - 4) : "••••";
    }

    // ------------------------------------------------------------------ demande d'une carte

    private void openRequest() {
        for (Card c : cards)
            if (c.status == Card.Status.PENDING) { shell.fail("Une demande de carte est déjà en cours d'examen."); return; }
        Sheet[] sheet = {null};
        Button close = new Button("Annuler", Button.Style.GHOST);
        JPanel content = Stack.v(8, applyView(() -> sheet[0].close()), close);
        sheet[0] = Sheet.open(this, content, 560);
        close.onClick(sheet[0]::close);
    }

    /** Choix de la gamme : onglets, grande carte, avantages et bouton de demande. */
    private JComponent applyView(Runnable done) {
        AccountInfo a = s.account;
        Card.Tier[] tiers = Card.Tier.values();
        String[] names = new String[tiers.length];
        for (int i = 0; i < tiers.length; i++) names[i] = tiers[i].label;
        int start = 0;
        for (int i = 0; i < tiers.length; i++) if (reason(tiers[i], a) == null) { start = i; break; }

        Segmented tabs = new Segmented(start, names);
        CardCarousel car = new CardCarousel(320);
        for (Card.Tier t : tiers) car.add((g, x, y, w, h) -> BankCard.paint(g, BankCard.of(t), x, y, w, h));
        JPanel info = Stack.v(14);
        Button apply = Button.primary("Demander");
        Card.Tier[] chosen = {tiers[start]};

        IntConsumer fill = i -> {
            Card.Tier t = tiers[i];
            chosen[0] = t;
            String why = reason(t, a);
            info.removeAll();
            info.add(Stack.v(4,
                    centered(UI.label(I18n.f("Carte {0}", t.label), 22, Theme.BOLD, Theme.LABEL)),
                    centered(UI.label(I18n.f("{0} / an", Format.money(t.annualFee)), 15, Theme.SEMIBOLD, Theme.ACCENT))));
            boolean salaryOk = a.monthlySalary + 1e-9 >= t.minSalary;
            JPanel perks = Stack.v(10,
                    perk(true, I18n.f("Paiements jusqu'à {0} par mois", Format.money(t.maxPayment))),
                    perk(true, I18n.f("Retraits jusqu'à {0} par mois", Format.money(t.maxWithdrawal))),
                    perk(true, I18n.tr("Paiement sans contact et achats en ligne")),
                    perk(true, I18n.tr("Blocage instantané depuis l'application")),
                    perk(salaryOk, t.minSalary <= 0 ? I18n.tr("Sans condition de revenu")
                            : I18n.f("Salaire à partir de {0}", Format.money(t.minSalary))));
            perks.setBorder(new EmptyBorder(4, 0, 4, 0));
            info.add(centered(fixed(perks, 380)));
            apply.setText(I18n.f("Demander la carte {0}", t.label));
            apply.setEnabled(why == null);
            JLabel note = UI.label(why == null ? " " : why, 13, Theme.MEDIUM, Theme.RED_TEXT);
            info.add(centered(note));
            info.revalidate();
            info.repaint();
        };
        tabs.onChange(i -> car.select(i, true));
        car.onChange(i -> { tabs.setSelected(i); fill.accept(i); });
        car.select(start, false);
        fill.accept(start);

        apply.onClick(() -> {
            apply.setBusy(true);
            UI.async(() -> s.bank().requestCard(s.token, chosen[0]), c -> {
                if (done != null) done.run();
                shell.ok("Demande de carte envoyée à votre conseiller");
                current = Integer.MAX_VALUE;
                load();
            }, m -> { apply.setBusy(false); shell.fail(m); });
        });

        JPanel head = Stack.v(4,
                centered(UI.label("Choisissez votre carte", 20, Theme.BOLD, Theme.LABEL)),
                centered(UI.caption("Votre conseiller examine la demande et vous répond rapidement.")));
        return Stack.v(16, head, centered(tabs), car, info, centered(fixed(apply, 380)));
    }

    private String reason(Card.Tier t, AccountInfo a) {
        if (a.monthlySalary + 1e-9 < t.minSalary) return "Salaire insuffisant";
        for (Card c : cards) if (c.held() && c.tier == t) return "Vous avez déjà cette carte";
        if (a.balance + 1e-9 < t.annualFee) return "Solde insuffisant pour la cotisation";
        return null;
    }

    private static JComponent perk(boolean ok, String text) {
        JComponent mark = new JComponent() {
            { setPreferredSize(new Dimension(22, 22)); }
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.hq(g0);
                Color c = ok ? Theme.GREEN : Theme.RED;
                g.setColor(Theme.alpha(c, 0.16));
                g.fillOval(0, 0, 22, 22);
                (ok ? Icons.CHECK : Icons.CLOSE).paint(g, 4, 4, 14, ok ? Theme.GREEN_TEXT : Theme.RED_TEXT);
                g.dispose();
            }
        };
        return Stack.h(10, mark, Stack.flex(UI.label(text, 14, Theme.REGULAR, ok ? Theme.LABEL : Theme.RED_TEXT)));
    }

    // ------------------------------------------------------------------ historique

    private JComponent historySection(List<Card> l) {
        List<JComponent> rows = new ArrayList<>();
        for (Card c : l) {
            boolean rejected = c.status == Card.Status.REJECTED;
            String when = c.decidedAt != null ? c.decidedAt.format(Format.DATE_TIME) : c.requestedAt.format(Format.DATE_TIME);
            String sub = (rejected ? I18n.f("Demande refusée le {0}", when) : I18n.f("Annulée le {0}", when))
                    + (c.note != null && !c.note.isEmpty() ? " · « " + I18n.tr(c.note) + " »" : "")
                    + (c.maskedNumber != null && !c.maskedNumber.isEmpty() ? " · " + last4(c) : "");
            JPanel row = Stack.h(12, new UI.IconBadge(rejected ? Icons.CLOSE : Icons.LOCK, Theme.SECONDARY, 34),
                    Stack.flex(Stack.v(2, UI.label(I18n.f("Carte {0}", c.tier.label), 15, Theme.SEMIBOLD, Theme.LABEL), UI.caption(sub))),
                    UI.label(c.status.label, 13, Theme.BOLD, Theme.SECONDARY));
            row.setBorder(new EmptyBorder(8, 0, 8, 0));
            rows.add(row);
        }
        return ClientShell.section("Historique", UI.separated(rows));
    }

    // ------------------------------------------------------------------ composants

    private static JComponent centered(JComponent c) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        p.setOpaque(false);
        p.add(c);
        return p;
    }

    private static JComponent fixed(JComponent c, int width) {
        JPanel p = new JPanel(new BorderLayout()) {
            @Override public Dimension getPreferredSize() {
                return new Dimension(width, c.getPreferredSize().height);
            }
        };
        p.setOpaque(false);
        p.add(c);
        return p;
    }

    private static JComponent pill(String text, Color c) {
        JLabel l = UI.label(text, 12, Theme.BOLD, c);
        l.setBorder(new EmptyBorder(3, 10, 3, 10));
        JPanel p = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.hq(g0);
                g.setColor(Theme.alpha(c, 0.13));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
                g.dispose();
            }
        };
        p.setOpaque(false);
        p.add(l);
        return p;
    }

    /** Dessine une carte du client : 4 derniers chiffres seulement, voile si bloquée ou en attente. */
    static void paintCard(Graphics2D g0, Card card, String holder, int x, int y, int w, int h) {
        Graphics2D g = (Graphics2D) g0.create();
        boolean pending = card.status == Card.Status.PENDING;
        String exp = card.expiry == null ? "••/••" : card.expiryText();
        String number = pending ? "" : last4(card);
        BankCard.paint(g, BankCard.of(card.tier), x, y, w, h, number, holder, exp);
        if (card.status == Card.Status.BLOCKED || pending) {
            int r = Math.round(w * 0.055f) * 2;
            g.setColor(new Color(10, 12, 20, pending ? 120 : 150));
            g.fillRoundRect(x, y, w, h, r, r);
            int d = Math.round(w * 0.12f);
            Icons icon = pending ? Icons.CALENDAR : Icons.LOCK;
            icon.paint(g, x + (w - d) / 2.0, y + h / 2.0 - d + 4, d, Color.WHITE);
            g.setFont(Theme.font(Math.max(11, w * 0.042f), Theme.BOLD));
            String t = I18n.tr(pending ? "En cours d'examen" : card.blockedByBank ? "Bloquée par la banque" : "Bloquée");
            g.setColor(Color.WHITE);
            g.drawString(t, x + (w - g.getFontMetrics().stringWidth(t)) / 2, y + h / 2 + Math.round(w * 0.08f));
        }
        g.dispose();
    }

    /** Bouton d'action rond avec sa légende, façon application mobile. */
    private static class Action extends JComponent {
        final Icons icon;
        final String text;
        final Color tint;
        Runnable run;
        final Spring hover = Spring.ui(0, this::repaint);

        Action(Icons icon, String text, Color tint, Runnable run) {
            this.icon = icon;
            this.text = text;
            this.tint = tint;
            this.run = run;
            setPreferredSize(new Dimension(88, 86));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { if (isEnabled()) hover.setTarget(1); }
                @Override public void mouseExited(MouseEvent e) { hover.setTarget(0); }
                @Override public void mouseClicked(MouseEvent e) { if (isEnabled() && Action.this.run != null) Action.this.run.run(); }
            });
        }

        @Override public void setEnabled(boolean b) {
            super.setEnabled(b);
            setCursor(Cursor.getPredefinedCursor(b ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            if (!isEnabled()) g.setComposite(AlphaComposite.SrcOver.derive(0.4f));
            int d = 56, x = (getWidth() - d) / 2, y = 2;
            g.setColor(Theme.alpha(tint, 0.12 + 0.10 * hover.value));
            g.fillOval(x, y, d, d);
            icon.paint(g, x + 16, y + 16, 24, tint);
            g.setFont(Theme.font(12.5f, Theme.MEDIUM));
            g.setColor(Theme.LABEL);
            String t = I18n.tr(text);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(t, (getWidth() - fm.stringWidth(t)) / 2, y + d + 10 + fm.getAscent());
            g.dispose();
        }
    }

    /** Carrousel de cartes : la carte choisie au centre, les voisines en retrait ; clic, glisser ou flèches. */
    static class CardCarousel extends JComponent {
        interface Face { void paint(Graphics2D g, int x, int y, int w, int h); }

        private final List<Face> faces = new ArrayList<>(), backs = new ArrayList<>();
        private final List<IntConsumer> listeners = new ArrayList<>();
        /** Retournement de la carte centrale : 0 = recto, 1 = verso. */
        private final Spring flip = new Spring(0, 0.3, 0.92, this::repaint);
        /** Faces déjà dessinées (image à la résolution de l'écran) : l'animation ne fait que les recopier. */
        private final java.util.Map<String, java.awt.image.BufferedImage> cache = new java.util.HashMap<>();
        private static final int PAD = 40; // marge pour l'ombre de la carte
        private Runnable onCardClick;
        private final int cardW, cardH;
        private final Spring pos = new Spring(0, 0.26, 1.0, this::repaint);
        private int index, pressX;

        CardCarousel(int cardW) {
            this.cardW = cardW;
            this.cardH = BankCard.height(cardW);
            setPreferredSize(new Dimension(cardW * 2, cardH + 64));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { pressX = e.getX(); }
                @Override public void mouseReleased(MouseEvent e) {
                    int dx = e.getX() - pressX, cx = getWidth() / 2;
                    int visual;
                    if (Math.abs(dx) > 40) visual = dx < 0 ? 1 : -1;
                    else if (e.getX() < cx - cardW / 2) visual = -1;
                    else if (e.getX() > cx + cardW / 2) visual = 1;
                    else { if (onCardClick != null) onCardClick.run(); return; }
                    select(index + visual * dir(), true);
                }
            });
        }

        private static int dir() { return I18n.rtl() ? -1 : 1; }

        void add(Face f) { add(f, null); }
        void add(Face front, Face back) { faces.add(front); backs.add(back); repaint(); }
        /** À appeler quand le contenu d'une face change (détails affichés ou masqués). */
        void refreshFaces() { cache.clear(); warmed = false; repaint(); }
        void onCardClick(Runnable r) { onCardClick = r; }
        boolean isFlipped() { return flip.target > 0.5; }
        private double lastScale = 0;
        private boolean warmed;

        void setFlipped(boolean b) {
            if (b && lastScale > 0 && index < backs.size() && backs.get(index) != null) {
                dropBacks();
                image(index, true, lastScale); // verso prêt AVANT de commencer : pas d'à-coup
            }
            flip.setTarget(b ? 1 : 0);
        }

        /** Oublie les images de verso (elles contiennent le numéro complet) ; les rectos restent. */
        void dropBacks() { cache.keySet().removeIf(k -> k.contains("b")); }

        /** Image de la face i (recto ou verso) à l'échelle de l'écran, dessinée une seule fois. */
        private java.awt.image.BufferedImage image(int i, boolean back, double scale) {
            String key = i + (back ? "b" : "f") + scale;
            java.awt.image.BufferedImage im = cache.get(key);
            if (im == null) {
                int w = (int) Math.ceil((cardW + 2 * PAD) * scale), h = (int) Math.ceil((cardH + 2 * PAD) * scale);
                GraphicsConfiguration gc = getGraphicsConfiguration();
                // image « compatible » : copiée par la carte graphique, bien plus vite qu'une image ordinaire
                im = gc != null ? gc.createCompatibleImage(w, h, Transparency.TRANSLUCENT)
                        : new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB_PRE);
                Graphics2D g = im.createGraphics();
                g.scale(scale, scale);
                (back ? backs.get(i) : faces.get(i)).paint(g, PAD, PAD, cardW, cardH);
                g.dispose();
                cache.put(key, im);
            }
            return im;
        }

        private void drawFace(Graphics2D g, int i, boolean back, int x, int y, int w, double sx) {
            double scale = Math.round(Math.max(1, g.getTransform().getScaleX()) * 4) / 4.0;
            if (scale != lastScale) {
                lastScale = scale;
                warmed = false;
            }
            if (!warmed) { // toutes les cartes dessinées d'avance, juste après le premier affichage
                warmed = true;
                SwingUtilities.invokeLater(() -> { for (int k = 0; k < faces.size(); k++) image(k, false, lastScale); });
            }
            java.awt.image.BufferedImage im = image(i, back, scale);
            double k = w / (double) cardW, fullW = (cardW + 2 * PAD) * k, dw = fullW * sx;
            double mid = x + w / 2.0;
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(im, (int) Math.round(mid - dw / 2), (int) Math.round(y - PAD * k),
                    (int) Math.max(1, Math.round(dw)), (int) Math.round((cardH + 2 * PAD) * k), null);
        }
        int index() { return index; }
        void onChange(IntConsumer l) { listeners.add(l); }

        void select(int i, boolean animate) {
            i = Math.max(0, Math.min(faces.size() - 1, i));
            if (animate) pos.setTarget(i); else pos.snap(i);
            if (i == index) return;
            index = i;
            for (IntConsumer l : new ArrayList<>(listeners)) l.accept(i);
            repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int cx = getWidth() / 2, top = 12;
            double step = cardW * 0.80;
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < faces.size(); i++) order.add(i);
            order.sort((p, q) -> Double.compare(Math.abs(q - pos.value), Math.abs(p - pos.value)));
            for (int i : order) {
                double off = i - pos.value, a = Math.min(1, Math.abs(off));
                if (Math.abs(off) > 1.25) continue;
                double sc = 1 - 0.18 * a;
                int w = (int) Math.round(cardW * sc), h = BankCard.height(w);
                int x = (int) Math.round(cx + dir() * off * step - w / 2.0), y = top + (cardH - h) / 2;
                Graphics2D c = (Graphics2D) g.create();
                c.setComposite(AlphaComposite.SrcOver.derive((float) Math.max(0, 1 - 0.65 * Math.abs(off))));
                double f = i == index ? Math.max(0, Math.min(1, flip.value)) : 0;
                if (f > 0.001 && backs.get(i) != null) {
                    // retournement autour de l'axe vertical : la carte s'amincit, puis le verso s'élargit
                    double sx = Math.max(0.02, Math.abs(Math.cos(Math.PI * f)));
                    drawFace(c, i, f >= 0.5, x, y, w, sx); // simple étirement horizontal (rapide)
                } else {
                    drawFace(c, i, false, x, y, w, 1);
                }
                c.dispose();
            }
            // flèches
            int ay = top + cardH / 2, r = 18;
            if (faces.size() > 1) {
                boolean canPrev = index > 0, canNext = index < faces.size() - 1;
                boolean leftOn = I18n.rtl() ? canNext : canPrev, rightOn = I18n.rtl() ? canPrev : canNext;
                if (leftOn) arrow(g, cx - cardW / 2 - 34, ay, r, -1);
                if (rightOn) arrow(g, cx + cardW / 2 + 34, ay, r, 1);
            }
            // points
            int n = faces.size();
            if (n > 1) {
                int dy = top + cardH + 30, gap = 8, active = 20, dot = 7;
                int total = (n - 1) * (dot + gap) + active;
                int x = cx - total / 2;
                for (int k = 0; k < n; k++) {
                    int i = I18n.rtl() ? n - 1 - k : k;
                    boolean on = i == index;
                    int w = on ? active : dot;
                    g.setColor(on ? Theme.ACCENT : Theme.alpha(Theme.SECONDARY, 0.35));
                    g.fillRoundRect(x, dy, w, dot, dot, dot);
                    x += w + gap;
                }
            }
            g.dispose();
        }

        private static void arrow(Graphics2D g, int cx, int cy, int r, int d) {
            g.setColor(Theme.alpha(Color.BLACK, 0.10));
            g.fillOval(cx - r, cy - r + 2, 2 * r, 2 * r);
            g.setColor(Theme.CARD);
            g.fillOval(cx - r, cy - r, 2 * r, 2 * r);
            g.setColor(Theme.SEPARATOR);
            g.drawOval(cx - r, cy - r, 2 * r, 2 * r);
            g.setColor(Theme.LABEL);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Path2D p = new Path2D.Float();
            p.moveTo(cx - 3 * d, cy - 6);
            p.lineTo(cx + 3 * d, cy);
            p.lineTo(cx - 3 * d, cy + 6);
            g.draw(p);
        }
    }
}
