package com.ebanking.banker;

import com.ebanking.common.*;
import com.ebanking.common.Currency;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.*;
import java.util.List;
import com.ebanking.ui.Stack;
import com.ebanking.ui.Spring;
import javax.swing.Timer;

/**
 * Espace banquier : clients et relevés, messagerie, demandes de crédit, taux de change.
 *
 *   java -cp out com.ebanking.banker.BankerApp [--host localhost] [--port 1099]
 */
public class BankerApp {

    static final int DASHBOARD = 0, CLIENTS = 1, OPENINGS = 2, WITHDRAWALS = 3, MESSAGES = 4, CREDITS = 5, CARDS = 6, RATES = 7, ASSISTANT = 8;

    private final JFrame frame = new JFrame("UstoPay — Banquier");
    private final PageHost root = new PageHost();
    private final int top;
    private String token;
    private Sidebar sidebar;
    private AssistantPanel mizan;   // une conversation Mizan par session, partagée par la page et la bulle flottante
    private MizanDock dock;
    private final PageHost host = new PageHost();
    private Timer poll;
    private String openConversation;
    private int lastPage = -1;
    private LiveListener listener;
    /** Réaction de la page affichée aux événements temps réel. */
    private java.util.function.Consumer<Notification> pageEvent = n -> { };

    BankerApp() {
        top = Theme.prepareFrame(frame);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE); // l'objet distant exporté garderait la JVM en vie
        JPanel p = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Theme.BG); // suit le thème actif
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        p.add(root);
        frame.setContentPane(p);
        frame.setMinimumSize(new Dimension(1000, 660));
        frame.setSize(1180, 760);
        frame.setLocationRelativeTo(null);
        root.show(login(), 0);
        frame.setVisible(true);
    }

    BankService bank() throws Exception { return Connection.get(); }

    void fail(String msg) {
        if (msg != null && msg.contains("session a expiré")) {
            if (poll != null) poll.stop();
            closeListener();
            token = null;
            root.show(login(), -1);
        }
        Toast.error(frame.getRootPane(), msg);
    }

    // ================================================================== réglages

    /** Après un changement de langue ou de thème : reconstruit l'interface, sans déconnecter le banquier. */
    private void restyle() {
        Theme.style(frame);
        if (token == null) {
            root.show(login(), 0);
        } else {
            int page = sidebar == null ? DASHBOARD : sidebar.getSelected();
            if (poll != null) poll.stop();
            closeListener();
            startPage = page;
            root.show(shell(), 0);
        }
        frame.repaint();
    }

    private int startPage = DASHBOARD;

    private void openSettings() {
        JPanel content = Stack.v(16);
        content.add(Stack.h(14, new UI.IconBadge(Icons.GEAR, Theme.ACCENT, 44), UI.label("Préférences", 19, Theme.BOLD, Theme.LABEL)));
        Sheet[] sheet = new Sheet[1];
        content.add(PrefsPanel.full(() -> { sheet[0].close(); restyle(); }));
        Button close = new Button("Fermer", Button.Style.SECONDARY);
        content.add(close);
        sheet[0] = Sheet.open(frame.getRootPane(), content, 560);
        close.onClick(sheet[0]::close);
    }

    // ================================================================== connexion

    private JComponent login() {
        UI.Card card = new UI.Card(28, 16);
        card.add(new UI.IconBadge(Icons.LOCK, Theme.INDIGO, 52));
        card.add(UI.label("Espace banquier", 26, Theme.BOLD, Theme.LABEL));
        card.add(UI.paragraph("Accès réservé au personnel de la banque."));
        Field pwd = new Field("Mot de passe", "Mot de passe banquier", true);
        JLabel err = UI.label(" ", 13, Theme.MEDIUM, Theme.RED_TEXT);
        Button go = Button.primary("Se connecter");
        card.add(pwd);
        card.add(err);
        card.add(go);
        card.add(UI.caption("Serveur : " + Connection.address()));
        JPanel prefs = new JPanel(new BorderLayout());
        prefs.setOpaque(false);
        prefs.add(PrefsPanel.quick(this::restyle), BorderLayout.LINE_START);
        card.add(prefs);
        Runnable submit = () -> {
            go.setBusy(true);
            UI.async(() -> bank().bankerLogin(pwd.text()), t -> {
                go.setBusy(false);
                token = t;
                root.show(shell(), 1);
            }, msg -> { go.setBusy(false); err.setText(msg); pwd.setText(""); pwd.focus(); });
        };
        go.onClick(submit);
        ((JTextField) pwd.input()).addActionListener(e -> submit.run());
        card.setPreferredSize(new Dimension(420, card.getPreferredSize().height));
        JPanel center = new JPanel(new GridBagLayout());
        center.setOpaque(false);
        center.add(card);
        SwingUtilities.invokeLater(pwd::focus);
        return center;
    }

    // ================================================================== coque

    private JComponent shell() {
        Button out = new Button("Déconnexion", Icons.LOGOUT, Button.Style.GHOST, true);
        out.onClick(() -> {
            poll.stop();
            closeListener();
            String t = token;
            UI.async(() -> { bank().logout(t); return null; }, x -> { }, m -> { });
            token = null;
            root.show(login(), -1);
        });
        Button settings = new Button(null, Icons.GEAR, Button.Style.GHOST, true);
        settings.setToolTipText("Préférences (langue, thème)");
        settings.onClick(this::openSettings);
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.add(out, BorderLayout.LINE_START);
        footer.add(settings, BorderLayout.LINE_END);

        sidebar = new Sidebar(top, Sidebar.brand("UstoPay", "Espace banquier"), footer);
        sidebar.add(Icons.CHART, "Tableau de bord");
        sidebar.add(Icons.USERS, "Clients");
        sidebar.add(Icons.PERSON, "Ouvertures de compte");
        sidebar.add(Icons.UPDOWN, "Guichet à valider");
        sidebar.add(Icons.CHAT, "Messagerie");
        sidebar.add(Icons.PERCENT, "Demandes de crédit");
        sidebar.add(Icons.CREDIT, "Cartes");
        sidebar.add(Icons.CURRENCY, "Taux de change");
        sidebar.add(Icons.MIZAN, "Mizan");
        mizan = new AssistantPanel(new AssistantPanel.Backend() {
            // [RMI] le jeton banquier donne à Mizan les droits du banquier, et seulement ceux-là
            public AssistantReply ask(String text) throws Exception { return bank().askAssistant(token, text); }
            public String answer(long id, boolean confirm, String password) throws Exception { return bank().answerAssistantAction(token, id, confirm, password); }
            public void reset() throws Exception { bank().resetAssistant(token); }
        }, "Bonjour ! Je suis Mizan, votre assistant. Je peux résumer l'activité, examiner un client ou une demande, rédiger des réponses "
                + "et préparer vos décisions (validations, refus, opérations au guichet) — vous confirmez chacune d'elles.",
                new String[] {"Qu'est-ce qui attend ma validation ?", "Résume l'activité de la banque", "Examine les demandes d'ouverture en attente", "Quels clients ont des messages non lus ?"},
                this::refreshBadge);
        sidebar.onSelect(this::navigate);

        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(sidebar, BorderLayout.LINE_START);
        p.add(host, BorderLayout.CENTER);
        dock = new MizanDock(p, mizan, "Votre assistant de travail");
        lastPage = -1;
        sidebar.select(startPage);
        startPage = DASHBOARD;

        if (poll != null) poll.stop();
        poll = new Timer(4000, e -> refreshBadge());
        poll.setInitialDelay(300);
        poll.start();
        subscribe();
        return p;
    }

    // ================================================================== temps réel (rappel RMI)

    private void subscribe() {
        String t = token;
        UI.async(() -> {
            LiveListener l = new LiveListener(n -> SwingUtilities.invokeLater(() -> onEvent(n)));
            try { bank().subscribe(t, l); } catch (Exception e) { l.close(); throw e; }
            return l;
        }, l -> {
            if (token == null || !token.equals(t)) { l.close(); return; }
            listener = l;
            poll.setDelay(20_000);
        }, msg -> Toast.error(frame.getRootPane(), "Notifications temps réel indisponibles : " + msg));
    }

    private void closeListener() {
        if (listener != null) { listener.close(); listener = null; }
    }

    private void onEvent(Notification n) {
        if (token == null) return;
        boolean quiet = n.kind == Notification.Kind.CLIENT_MESSAGE && n.account != null && n.account.equals(openConversation);
        if (!quiet && n.kind != Notification.Kind.RATES) {
            Icons icon = n.kind == Notification.Kind.CLIENT_MESSAGE ? Icons.CHAT
                    : n.kind == Notification.Kind.WITHDRAWAL_REQUEST ? Icons.UPDOWN
                    : n.kind == Notification.Kind.CARD_REQUEST ? Icons.CREDIT : Icons.PERSON;
            boolean orange = n.kind == Notification.Kind.WITHDRAWAL_REQUEST || n.kind == Notification.Kind.CARD_REQUEST;
            Toast.notify(frame.getRootPane(), n.title, n.text, icon, orange ? Theme.ORANGE : Theme.ACCENT);
        }
        refreshBadge();
        pageEvent.accept(n);
    }

    private void refreshBadge() {
        if (token == null) return;
        UI.async(() -> bank().unreadByAccount(token), m -> {
            int n = 0;
            for (Map.Entry<String, Integer> e : m.entrySet()) if (!e.getKey().equals(openConversation)) n += e.getValue();
            sidebar.setBadge(MESSAGES, n);
        }, this::fail);
        UI.async(() -> bank().listWithdrawalRequests(token), l -> {
            int n = 0;
            for (WithdrawalRequest w : l) if (w.status == WithdrawalRequest.Status.PENDING) n++;
            sidebar.setBadge(WITHDRAWALS, n);
        }, m -> { });
        UI.async(() -> bank().listCards(token), l -> {
            int n = 0;
            for (Card c : l) if (c.status == Card.Status.PENDING) n++;
            sidebar.setBadge(CARDS, n);
        }, m -> { });
        UI.async(() -> bank().listAccounts(token), l -> {
            int n = 0;
            for (AccountInfo a : l) if (a.status == AccountStatus.PENDING) n++;
            sidebar.setBadge(OPENINGS, n);
        }, m -> { });
    }

    private void navigate(int page) {
        openConversation = null;
        pageEvent = n -> { };
        JComponent c;
        switch (page) {
            case DASHBOARD: c = dashboardPage(); break;
            case CLIENTS: c = new ClientsPage(); break;
            case OPENINGS: c = openingsPage(); break;
            case WITHDRAWALS: c = withdrawalsPage(); break;
            case MESSAGES: c = new MessagesPage(); break;
            case CREDITS: c = creditsPage(); break;
            case CARDS: c = cardsPage(); break;
            case RATES: c = ratesPage(); break;
            case ASSISTANT: c = assistantPage(); break;
            default: c = dashboardPage();
        }
        int dir = lastPage < 0 ? 0 : Integer.signum(page - lastPage);
        lastPage = page;
        if (dock != null) dock.setButtonVisible(page != ASSISTANT);
        host.show(c, dir);
    }

    static JComponent header(String title, String subtitle) {
        return Stack.v(4, UI.title(title), UI.caption(subtitle));
    }

    static UI.Card card(String title, Component... content) {
        UI.Card c = new UI.Card(20, 12);
        if (title != null) c.add(UI.heading(title));
        for (Component x : content) c.add(x);
        return c;
    }

    /** Élément de liste sélectionnable (client, conversation). */
    static class ListRow extends JPanel {
        boolean selected;
        final Spring hover = Spring.ui(0, this::repaint);

        ListRow(String title, String subtitle, String trailing, int badge, Runnable onClick) {
            super(new BorderLayout(10, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(10, 12, 10, 12));
            JPanel text = Stack.v(2, UI.label(title, 14, Theme.SEMIBOLD, Theme.LABEL), UI.caption(subtitle));
            add(new UI.IconBadge(Icons.PERSON, Theme.ACCENT, 34), BorderLayout.LINE_START);
            add(text, BorderLayout.CENTER);
            JPanel right = Stack.v(4);
            if (trailing != null) right.add(UI.label(trailing, 13, Theme.SEMIBOLD, Theme.LABEL));
            if (badge > 0) {
                JLabel b = UI.label(badge + " nouveau" + (badge > 1 ? "x" : ""), 12, Theme.BOLD, Theme.RED_TEXT);
                right.add(b);
            }
            add(right, BorderLayout.LINE_END);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { onClick.run(); }
                @Override public void mouseEntered(MouseEvent e) { hover.setTarget(1); }
                @Override public void mouseExited(MouseEvent e) { hover.setTarget(0); }
            });
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            if (selected) g.setColor(Theme.alpha(Theme.ACCENT, 0.10));
            else g.setColor(Theme.alpha(Theme.OVERLAY, (Theme.dark ? 0.07 : 0.04) * hover.value));
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
            g.dispose();
        }
    }

    // ================================================================== clients

    private class ClientsPage extends JPanel {
        private List<AccountInfo> accounts = new ArrayList<>();
        private final JPanel list = Stack.v(4);
        private final JPanel detail = new JPanel(new BorderLayout());
        private final Field search = new Field(null, "Rechercher (nom, n° de compte)");
        private String selected;
        private final JLabel total = UI.caption(" ");

        ClientsPage() {
            super(new BorderLayout(20, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(28, 28, 28, 28));
            detail.setOpaque(false);

            JPanel left = new JPanel(new BorderLayout(0, 14));
            left.setOpaque(false);
            left.setPreferredSize(new Dimension(340, 400));
            left.add(Stack.v(12, header("Clients", "Comptes ouverts en ligne"), search, total), BorderLayout.NORTH);
            UI.Page lp = new UI.Page(4);
            lp.setBorder(new EmptyBorder(0, 0, 0, 4));
            lp.add(list);
            left.add(UI.scroll(lp), BorderLayout.CENTER);
            add(left, BorderLayout.LINE_START);
            add(detail, BorderLayout.CENTER);
            detail.add(UI.empty(Icons.USERS, "Sélectionnez un client"));

            search.onChange(this::render);
            String pending = pendingClient;
            pendingClient = null;
            reload(pending);
            pageEvent = n -> { if (n.kind == Notification.Kind.NEW_ACCOUNT) reload(selected); };
        }

        /** Recharge la liste et, si demandé, réaffiche la fiche du client (avec ses données à jour). */
        private void reload(String reopen) {
            UI.async(() -> bank().listAccounts(token), l -> {
                accounts = l;
                double sum = 0;
                for (AccountInfo a : l) sum += a.balance;
                total.setText(l.size() + " compte(s) · encours total " + Format.money(sum));
                render();
                if (reopen != null) for (AccountInfo a : l) if (a.accountNumber.equals(reopen)) open(a);
            }, BankerApp.this::fail);
        }

        private void render() {
            String q = search.text().toLowerCase(Locale.FRENCH);
            String qd = Format.digits(q);
            list.removeAll();
            for (AccountInfo a : accounts) {
                if (!q.isEmpty() && !a.fullName().toLowerCase(Locale.FRENCH).contains(q)
                        && (qd.isEmpty() || !a.accountNumber.contains(qd))) continue;
                ListRow r = new ListRow(a.fullName(), Format.account(a.accountNumber)
                        + (a.status != AccountStatus.ACTIVE ? " · " + I18n.tr(a.status.label) : ""), Format.money(a.balance), 0, () -> open(a));
                r.selected = a.accountNumber.equals(selected);
                list.add(r);
            }
            if (list.getComponentCount() == 0) list.add(UI.empty(Icons.SEARCH, "Aucun client"));
            list.revalidate();
            list.repaint();
        }

        private void open(AccountInfo a) {
            selected = a.accountNumber;
            render();
            JPanel txs = Stack.v(0, UI.empty(Icons.LIST, "Chargement…"));
            UI.Page p = new UI.Page(18);
            p.setBorder(new EmptyBorder(0, 4, 0, 8));
            Color stColor = a.status == AccountStatus.ACTIVE ? Theme.GREEN_TEXT : a.status == AccountStatus.PENDING ? Theme.ORANGE_TEXT
                    : a.status == AccountStatus.FROZEN || a.status == AccountStatus.REJECTED ? Theme.RED_TEXT : Theme.SECONDARY;
            JLabel st = UI.label("● " + a.status.label, 13, Theme.SEMIBOLD, stColor);
            if (a.statusReason != null && !a.statusReason.isEmpty()) st.setToolTipText("Motif : " + a.statusReason);
            p.add(Stack.h(14, new UI.IconBadge(a.status == AccountStatus.ACTIVE ? Icons.PERSON : Icons.LOCK,
                            a.status == AccountStatus.ACTIVE ? Theme.ACCENT : stColor, 52),
                    Stack.flex(Stack.v(2, UI.label(a.fullName(), 24, Theme.BOLD, Theme.LABEL),
                            Stack.h(10, UI.caption("Compte n° " + Format.account(a.accountNumber)), st)))));

            // actions du banquier sur le compte
            boolean closedAcc = !a.status.usable();
            JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 0));
            actions.setOpaque(false);
            if (a.status == AccountStatus.PENDING)
                actions.add(new Button("Examiner la demande", Icons.PERSON, Button.Style.PRIMARY, true).onClick(() -> sidebar.select(OPENINGS)));
            if (!closedAcc) {
                actions.add(new Button("Opération au guichet", Icons.UPDOWN, Button.Style.PRIMARY, true).onClick(() -> counterSheet(a)));
                if (a.status == AccountStatus.FROZEN)
                    actions.add(new Button("Débloquer", Icons.CHECK, Button.Style.SECONDARY, true).onClick(() -> statusSheet(a, AccountStatus.ACTIVE)));
                else
                    actions.add(new Button("Bloquer", Icons.LOCK, Button.Style.SECONDARY, true).onClick(() -> statusSheet(a, AccountStatus.FROZEN)));
                actions.add(new Button("Réinitialiser le mot de passe", Icons.LOCK, Button.Style.SECONDARY, true).onClick(() -> resetPassword(a)));
                actions.add(new Button("Clôturer", Icons.CLOSE, Button.Style.GHOST, true).onClick(() -> statusSheet(a, AccountStatus.CLOSED)));
            }
            if (actions.getComponentCount() > 0) p.add(actions);

            p.add(Stack.cols(3, 14, stat("Compte courant", Format.money(a.balance)), stat("Compte euros", Format.money(a.balanceEur, Currency.EUR)),
                    stat("Compte dollars", Format.money(a.balanceUsd, Currency.USD))));
            p.add(Stack.cols(3, 14, stat("Âge", a.age() + " ans"), stat("Salaire", Format.money(a.monthlySalary)),
                    stat("Statut", I18n.tr(a.status.label) + (a.statusReason == null || a.statusReason.isEmpty() ? "" : " · " + a.statusReason))));
            p.add(card("Fiche client", UI.separated(Arrays.asList(
                    UI.infoRow("Date de naissance", a.birthDate.format(Format.DATE)),
                    UI.infoRow("E-mail", a.email),
                    UI.infoRow("Téléphone", a.phone),
                    UI.infoRow("Adresse", a.address == null || a.address.isEmpty() ? "—" : a.address),
                    UI.infoRow("Client depuis", a.createdAt.format(Format.DATE_TIME))))));
            Button write = new Button("Écrire au client", Icons.CHAT, Button.Style.SECONDARY, true);
            write.onClick(() -> { pendingConversation = a.accountNumber; sidebar.select(MESSAGES); });
            JPanel cardsBox = Stack.v(0);
            UI.Card cardsCard = card("Cartes bancaires", cardsBox);
            cardsCard.setVisible(false);
            p.add(cardsCard);
            UI.async(() -> bank().listCards(token), l -> {
                List<JComponent> rows = new ArrayList<>();
                for (Card c : l) if (c.accountNumber.equals(a.accountNumber)) rows.add(cardRow(c, () -> open(a)));
                cardsBox.removeAll();
                if (!rows.isEmpty()) { cardsBox.add(UI.separated(rows)); cardsCard.setVisible(true); p.revalidate(); }
            }, this::failLocal);
            JPanel credits = Stack.v(0);
            UI.Card creditsCard = card("Crédits", credits);
            creditsCard.setVisible(false);
            p.add(creditsCard);
            Button pdf = new Button("PDF", Icons.DOWNLOAD, Button.Style.SECONDARY, true).onClick(() -> exportPdf(a));
            pdf.setToolTipText("Exporter le relevé en PDF");
            p.add(card(null, Stack.h(8, Stack.flex(UI.heading("Relevé de compte")), pdf, write), txs));
            UI.async(() -> bank().getCreditsOf(token, a.accountNumber), l -> {
                List<JComponent> rows = new ArrayList<>();
                for (CreditRequest c : l) {
                    if (c.status != CreditRequest.Status.ACCEPTED) continue;
                    Button sch = new Button("Échéancier", Icons.CALENDAR, Button.Style.SECONDARY, true);
                    sch.onClick(() -> UI.async(() -> bank().getScheduleOf(token, c.id), s -> Widgets.showSchedule(frame.getRootPane(), c, s), this::failLocal));
                    JPanel row = Stack.h(12, new UI.IconBadge(Icons.PERCENT, c.closed ? Theme.TERTIARY : Theme.GREEN_TEXT, 34),
                            Stack.flex(Stack.v(2, UI.label("Crédit n°" + c.id + " · " + Format.money(c.amount) + " · " + c.months + " mois", 14, Theme.SEMIBOLD, Theme.LABEL),
                                    UI.caption(c.closed ? "Remboursé" : c.paidInstallments + "/" + c.months + " échéances · restant dû " + Format.money(c.remainingPrincipal)))), sch);
                    row.setBorder(new EmptyBorder(8, 0, 8, 0));
                    rows.add(row);
                }
                if (!rows.isEmpty()) { credits.add(UI.separated(rows)); creditsCard.setVisible(true); p.revalidate(); }
            }, this::failLocal);
            detail.removeAll();
            detail.add(UI.scroll(p));
            detail.revalidate();
            detail.repaint();
            UI.async(() -> bank().getStatementOf(token, a.accountNumber), l -> {
                txs.removeAll();
                txs.add(Widgets.txList(l));
                txs.revalidate();
                txs.repaint();
            }, BankerApp.this::fail);
        }

        private void failLocal(String m) { BankerApp.this.fail(m); }

        /** Versement ou retrait au guichet, dans la devise choisie. */
        private void counterSheet(AccountInfo a) {
            Segmented kind = new Segmented(0, "Versement", "Retrait");
            Segmented cur = new Segmented(0, "DZD", "EUR", "USD");
            Field amount = new Field("Montant", "0,00").suffix("DA");
            Field label = new Field("Libellé (facultatif)", "Ex. : dépôt d'espèces");
            JLabel avail = UI.caption(" ");
            Runnable upd = () -> {
                Currency c = Currency.values()[cur.getSelected()];
                amount.suffix(c.symbol);
                avail.setText("Solde " + c + " du client : " + Format.money(a.balance(c), c));
            };
            cur.onChange(i -> upd.run());
            upd.run();
            Button cancel = new Button("Annuler", Button.Style.GHOST);
            Button ok = Button.primary("Valider l'opération");
            JPanel content = Stack.v(14,
                    Stack.h(14, new UI.IconBadge(Icons.UPDOWN, Theme.ACCENT, 44),
                            Stack.v(2, UI.label("Opération au guichet", 19, Theme.BOLD, Theme.LABEL), UI.caption(a.fullName() + " · " + Format.account(a.accountNumber)))),
                    Stack.h(12, kind, cur), amount, label, avail, Stack.cols(2, 10, cancel, ok));
            Sheet sh = Sheet.open(frame.getRootPane(), content, 460);
            cancel.onClick(sh::close);
            ok.onClick(() -> {
                double v = Format.parseAmount(amount.text());
                if (Double.isNaN(v) || v <= 0) { amount.setError("Montant invalide."); return; }
                Currency c = Currency.values()[cur.getSelected()];
                boolean dep = kind.getSelected() == 0;
                ok.setBusy(true);
                UI.async(() -> bank().counterOperation(token, a.accountNumber, c, v, dep, label.text()), t -> {
                    sh.close();
                    Toast.success(frame.getRootPane(), (dep ? "Versement de " : "Retrait de ") + Format.money(v, c) + " enregistré");
                    reload(a.accountNumber);
                }, m -> { ok.setBusy(false); amount.setError(m); });
            });
        }

        /** Bloquer, débloquer ou clôturer un compte, avec un motif. */
        private void statusSheet(AccountInfo a, AccountStatus target) {
            String title, msg, action;
            switch (target) {
                case FROZEN:
                    title = "Bloquer le compte"; action = "Bloquer le compte";
                    msg = "Le client pourra se connecter et consulter son compte, mais aucun mouvement d'argent ne sera possible "
                            + "(virements, retraits, change, crédit). Il est prévenu immédiatement.";
                    break;
                case CLOSED:
                    title = "Clôturer le compte"; action = "Clôturer définitivement";
                    msg = "Les soldes (DZD, EUR, USD) doivent être nuls et aucun crédit ne doit être en cours. "
                            + "Le client est déconnecté et ne pourra plus se connecter. Cette action est irréversible.";
                    break;
                default:
                    title = "Débloquer le compte"; action = "Débloquer";
                    msg = "Le client retrouve l'usage normal de son compte.";
            }
            Field reason = new Field(target == AccountStatus.ACTIVE ? "Commentaire (facultatif)" : "Motif", "Ex. : opération suspecte");
            Button cancel = new Button("Annuler", Button.Style.GHOST);
            Button ok = new Button(action, target == AccountStatus.ACTIVE ? Button.Style.PRIMARY : Button.Style.DESTRUCTIVE);
            JPanel content = Stack.v(14,
                    Stack.h(14, new UI.IconBadge(target == AccountStatus.ACTIVE ? Icons.CHECK : Icons.LOCK,
                            target == AccountStatus.ACTIVE ? Theme.GREEN_TEXT : Theme.RED, 44),
                            Stack.v(2, UI.label(title, 19, Theme.BOLD, Theme.LABEL), UI.caption(a.fullName()))),
                    new UI.TextBlock(msg, 14, Theme.REGULAR, Theme.SECONDARY).maxWidth(400),
                    reason, Stack.cols(2, 10, cancel, ok));
            Sheet sh = Sheet.open(frame.getRootPane(), content, 460);
            cancel.onClick(sh::close);
            ok.onClick(() -> {
                ok.setBusy(true);
                UI.async(() -> { bank().setAccountStatus(token, a.accountNumber, target, reason.text()); return null; }, x -> {
                    sh.close();
                    Toast.success(frame.getRootPane(), "Compte de " + a.fullName() + " : " + target.label.toLowerCase(Locale.FRENCH));
                    reload(a.accountNumber);
                }, m -> { ok.setBusy(false); reason.setError(m); });
            });
        }

        private void exportPdf(AccountInfo a) {
            UI.async(() -> bank().getStatementOf(token, a.accountNumber), l -> {
                JFileChooser fc = new JFileChooser();
                fc.setSelectedFile(new java.io.File("releve_" + a.accountNumber + "_complet.pdf"));
                if (fc.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
                try {
                    java.nio.file.Files.write(fc.getSelectedFile().toPath(), StatementPdf.build(a, l, Currency.DZD, null, null, "depuis l'ouverture"));
                    Toast.success(frame.getRootPane(), "Relevé PDF enregistré");
                } catch (Exception e) {
                    fail("Export impossible : " + e.getMessage());
                }
            }, this::failLocal);
        }
    }

    private String pendingConversation, pendingClient;

    private static JComponent stat(String k, String v) {
        UI.Card c = new UI.Card(14, 4);
        c.add(UI.caption(k));
        c.add(new UI.TextBlock(v, 17, Theme.BOLD, Theme.LABEL));
        return c;
    }

    // ================================================================== messagerie

    private class MessagesPage extends JPanel {
        private final JPanel list = Stack.v(4);
        private final JPanel right = new JPanel(new BorderLayout(0, 12));
        private final Timer refresh;
        private List<AccountInfo> accounts = new ArrayList<>();
        private Map<String, Integer> unread = new HashMap<>();
        private Widgets.ChatView chat;
        private JLabel chatTitle;

        MessagesPage() {
            super(new BorderLayout(20, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(28, 28, 28, 28));
            right.setOpaque(false);
            right.add(UI.empty(Icons.CHAT, "Sélectionnez une conversation"));

            JPanel left = new JPanel(new BorderLayout(0, 14));
            left.setOpaque(false);
            left.setPreferredSize(new Dimension(320, 400));
            left.add(header("Messagerie", "Conversations avec les clients"), BorderLayout.NORTH);
            UI.Page lp = new UI.Page(4);
            lp.setBorder(new EmptyBorder(0, 0, 0, 4));
            lp.add(list);
            left.add(UI.scroll(lp), BorderLayout.CENTER);
            add(left, BorderLayout.LINE_START);
            UI.Card c = new UI.Card(new BorderLayout(), 16);
            c.add(right);
            add(c, BorderLayout.CENTER);

            String pending = pendingConversation;
            pendingConversation = null;
            reload(() -> { if (pending != null) open(pending); });
            pageEvent = n -> { if (n.kind == Notification.Kind.CLIENT_MESSAGE) { reload(null); loadChat(); } };
            refresh = new Timer(listener != null ? 15000 : 3000, e -> { if (isShowing()) { reload(null); loadChat(); } });
            refresh.start();
        }

        @Override public void removeNotify() { super.removeNotify(); refresh.stop(); }

        private void reload(Runnable then) {
            UI.async(() -> new Object[] {bank().listAccounts(token), bank().unreadByAccount(token)}, r -> {
                @SuppressWarnings("unchecked") List<AccountInfo> l = (List<AccountInfo>) r[0];
                @SuppressWarnings("unchecked") Map<String, Integer> u = (Map<String, Integer>) r[1];
                accounts = l;
                unread = u;
                // conversations non lues en premier
                accounts.sort((a, b) -> Integer.compare(u.getOrDefault(b.accountNumber, 0), u.getOrDefault(a.accountNumber, 0)));
                renderList();
                if (then != null) then.run();
            }, BankerApp.this::fail);
        }

        private void renderList() {
            list.removeAll();
            for (AccountInfo a : accounts) {
                int n = a.accountNumber.equals(openConversation) ? 0 : unread.getOrDefault(a.accountNumber, 0);
                ListRow r = new ListRow(a.fullName(), Format.account(a.accountNumber), null, n, () -> open(a.accountNumber));
                r.selected = a.accountNumber.equals(openConversation);
                list.add(r);
            }
            if (accounts.isEmpty()) list.add(UI.empty(Icons.USERS, "Aucun client"));
            list.revalidate();
            list.repaint();
        }

        private void open(String account) {
            openConversation = account;
            AccountInfo a = null;
            for (AccountInfo x : accounts) if (x.accountNumber.equals(account)) a = x;
            right.removeAll();
            chatTitle = UI.label(a == null ? Format.account(account) : a.fullName(), 18, Theme.BOLD, Theme.LABEL);
            right.add(Stack.v(2, chatTitle, UI.caption("Compte n° " + Format.account(account))), BorderLayout.NORTH);
            chat = new Widgets.ChatView(true, text ->
                    UI.async(() -> { bank().replyMessage(token, account, text); return bank().getConversation(token, account); },
                            l -> chat.setMessages(l), BankerApp.this::fail));
            right.add(chat, BorderLayout.CENTER);
            right.revalidate();
            right.repaint();
            renderList();
            loadChat();
            chat.focusInput();
            refreshBadge();
        }

        private void loadChat() {
            String acc = openConversation;
            Widgets.ChatView view = chat;
            if (acc == null || view == null) return;
            UI.async(() -> bank().getConversation(token, acc), l -> { if (view == chat) view.setMessages(l); }, BankerApp.this::fail);
        }
    }

    // ================================================================== tableau de bord

    private JComponent dashboardPage() {
        UI.Page p = new UI.Page(20);
        JLabel updated = UI.caption("Chargement…");
        p.add(Stack.h(12, Stack.flex(Stack.v(4, UI.title("Tableau de bord"), updated)),
                new Button("Actualiser", Icons.REPEAT, Button.Style.SECONDARY, true).onClick(() -> sidebarReload(DASHBOARD))));
        JPanel body = Stack.v(20);
        p.add(body);
        UI.async(() -> bank().getStats(token), st -> {
            updated.setText("Calculé par le serveur le " + st.computedAt.format(Format.DATE_TIME) + " · mis à jour en temps réel");
            body.add(Stack.cols(4, 14,
                    kpi("Clients actifs", String.valueOf(st.active), st.frozen + " bloqué(s) · " + st.closed + " clôturé(s)"),
                    kpi("Dépôts en dinars", Format.money(st.depositsDzd), "Encours total ≈ " + Format.money(st.totalInDzd)),
                    kpi("Dépôts en devises", Format.money(st.depositsEur, Currency.EUR), Format.money(st.depositsUsd, Currency.USD)),
                    kpi("Crédits en cours", String.valueOf(st.creditsRunning), "Capital restant dû " + Format.money(st.creditOutstanding))));

            double tin = 0, tout = 0;
            for (int i = 0; i < st.days.length; i++) { tin += st.inflows[i]; tout += st.outflows[i]; }
            UI.Card vol = card(null,
                    Stack.h(8, Stack.flex(Stack.v(2, UI.heading("Mouvements en dinars sur 14 jours"),
                            UI.caption(st.operationsTotal + " opération(s) · survolez une journée pour le détail"))),
                            Charts.legend(new String[] {"Entrées", "Sorties"}, new Color[] {Charts.SERIES_1, Charts.SERIES_2},
                                    new String[] {Format.money(tin), Format.money(tout)})),
                    new Charts.Volume(st.days, st.inflows, st.outflows, st.operations));
            body.add(vol);

            List<String> names = new ArrayList<>(), subs = new ArrayList<>();
            for (String[] c : st.topClients) { names.add(c[0]); subs.add(Format.account(c[1])); }
            JComponent ranking = names.isEmpty() ? UI.empty(Icons.USERS, "Aucun client") : new Charts.Ranking(names, subs, st.topBalances);

            int decided = st.creditsAccepted + st.creditsRefused;
            Button goW = new Button(st.pendingWithdrawals > 0 ? "Valider" : "Voir", null, Button.Style.PLAIN, true).onClick(() -> sidebar.select(WITHDRAWALS));
            Button goM = new Button("Ouvrir", null, Button.Style.PLAIN, true).onClick(() -> sidebar.select(MESSAGES));
            JComponent todo = UI.separated(Arrays.asList(
                    todoRow(Icons.UPDOWN, st.pendingWithdrawals > 0 ? Theme.ORANGE : Theme.TERTIARY,
                            st.pendingWithdrawals + " opération(s) au guichet à valider", "Versements et retraits importants", goW),
                    todoRow(Icons.CHAT, st.unreadMessages > 0 ? Theme.ACCENT : Theme.TERTIARY,
                            st.unreadMessages + " message(s) non lu(s)", "Messagerie clients", goM),
                    todoRow(Icons.REPEAT, Theme.TERTIARY, st.standingOrders + " virement(s) permanent(s) actif(s)",
                            "Exécutés automatiquement par le serveur", null),
                    todoRow(Icons.PERCENT, Theme.TERTIARY, st.creditsAccepted + " crédit(s) accordé(s) sur " + decided,
                            decided == 0 ? "Aucune demande" : Format.percent(st.creditsAccepted / (double) decided) + " d'acceptation · "
                                    + Format.money(st.creditAmountAccepted) + " prêtés", null)));
            body.add(Stack.cols(2, 16, card("Plus gros dépôts (DZD)", ranking), card("À traiter", todo)));
            body.revalidate();
            body.repaint();
        }, this::fail);
        pageEvent = n -> { if (n.kind != Notification.Kind.RATES) sidebarReload(DASHBOARD); };
        return UI.scroll(p);
    }

    /** Reconstruit la page affichée (sans animation de transition latérale). */
    private void sidebarReload(int page) {
        if (sidebar.getSelected() != page) return;
        lastPage = page;
        navigate(page);
    }

    private static JComponent kpi(String k, String v, String sub) {
        UI.Card c = new UI.Card(16, 4);
        c.add(UI.caption(k));
        c.add(new UI.TextBlock(v, 21, Theme.BOLD, Theme.LABEL));
        c.add(new UI.TextBlock(sub, 12, Theme.REGULAR, Theme.SECONDARY));
        return c;
    }

    private static JComponent todoRow(Icons icon, Color tint, String title, String sub, JComponent action) {
        JPanel row = Stack.h(12, new UI.IconBadge(icon, tint, 34),
                Stack.flex(Stack.v(2, UI.label(title, 14, Theme.SEMIBOLD, Theme.LABEL), UI.caption(sub))));
        if (action != null) row.add(action);
        row.setBorder(new EmptyBorder(8, 0, 8, 0));
        return row;
    }

    // ================================================================== retraits à valider

    private JComponent withdrawalsPage() {
        UI.Page p = new UI.Page(20);
        p.add(header("Guichet à valider", "Versements à recevoir au guichet, et retraits de plus de "
                + Format.money(BankService.LARGE_WITHDRAWAL) + " demandés en ligne"));
        JPanel pending = Stack.v(0, UI.empty(Icons.UPDOWN, "Chargement…"));
        JPanel done = Stack.v(0);
        UI.Card doneCard = card("Historique", done);
        p.add(card("En attente", pending));
        p.add(doneCard);
        Runnable[] load = new Runnable[1];
        load[0] = () -> UI.async(() -> bank().listWithdrawalRequests(token), l -> {
            List<JComponent> a = new ArrayList<>(), b = new ArrayList<>();
            for (WithdrawalRequest w : l) {
                String sub = w.clientName + " · " + Format.account(w.accountNumber) + " · demandé le " + w.date.format(Format.DATE_TIME)
                        + " · « " + w.label + " »";
                if (w.status == WithdrawalRequest.Status.PENDING) {
                    // un versement ne dépend pas du solde : il se valide une fois l'argent reçu au guichet
                    boolean enough = w.deposit || w.clientBalance + 1e-9 >= w.amount;
                    Field note = new Field(null, "Commentaire pour le client (facultatif)");
                    Button approve = new Button(w.deposit ? "Argent reçu" : "Valider", Icons.CHECK, Button.Style.PRIMARY, true);
                    Button reject = new Button("Refuser", Icons.CLOSE, Button.Style.SECONDARY, true);
                    approve.setEnabled(enough);
                    approve.onClick(() -> decide(w, true, note.text(), approve, load[0]));
                    reject.onClick(() -> decide(w, false, note.text(), reject, load[0]));
                    JPanel row = Stack.v(8,
                            Stack.h(12, new UI.IconBadge(w.deposit ? Icons.IN : Icons.OUT, w.deposit ? Theme.GREEN_TEXT : Theme.ORANGE, 38),
                                    Stack.flex(Stack.v(2, UI.label((w.deposit ? "Versement · " : "Retrait · ") + Format.money(w.amount), 17, Theme.BOLD, Theme.LABEL), UI.caption(sub),
                                            w.deposit ? UI.label("Validez quand le client vous a remis l'argent.", 13, Theme.MEDIUM, Theme.SECONDARY)
                                            : UI.label("Solde actuel du client : " + Format.money(w.clientBalance)
                                                    + (enough ? "" : " — insuffisant"), 13, Theme.MEDIUM, enough ? Theme.SECONDARY : Theme.RED_TEXT)))),
                            Stack.h(8, Stack.flex(note), reject, approve));
                    row.setBorder(new EmptyBorder(10, 0, 10, 0));
                    a.add(row);
                } else {
                    boolean ok = w.status == WithdrawalRequest.Status.APPROVED;
                    JPanel row = Stack.h(12, new UI.IconBadge(ok ? Icons.CHECK : Icons.CLOSE, ok ? Theme.GREEN_TEXT : Theme.RED, 34),
                            Stack.flex(Stack.v(2, UI.label((w.deposit ? "Versement · " : "Retrait · ") + Format.money(w.amount) + " · " + w.clientName, 14, Theme.SEMIBOLD, Theme.LABEL),
                                    UI.caption("Traité le " + w.decidedAt.format(Format.DATE_TIME)
                                            + (w.note == null || w.note.isEmpty() ? "" : " · « " + w.note + " »")))),
                            UI.label(w.status.label, 13, Theme.BOLD, ok ? Theme.GREEN_TEXT : Theme.RED_TEXT));
                    row.setBorder(new EmptyBorder(8, 0, 8, 0));
                    b.add(row);
                }
            }
            pending.removeAll();
            pending.add(a.isEmpty() ? UI.empty(Icons.CHECK, "Aucune demande en attente") : UI.separated(a));
            done.removeAll();
            if (!b.isEmpty()) done.add(UI.separated(b));
            doneCard.setVisible(!b.isEmpty());
            p.revalidate();
            p.repaint();
        }, this::fail);
        load[0].run();
        pageEvent = n -> { if (n.kind == Notification.Kind.WITHDRAWAL_REQUEST) load[0].run(); };
        return UI.scroll(p);
    }

    // ================================================================== ouvertures de compte

    /** Demandes d'ouverture de compte faites en ligne : le banquier les valide ou les refuse. */
    private JComponent openingsPage() {
        UI.Page p = new UI.Page(20);
        p.add(header("Ouvertures de compte", "Vérifiez l'identité des nouveaux clients avant d'activer leur compte"));
        JPanel pending = Stack.v(0, UI.empty(Icons.PERSON, "Chargement…"));
        JPanel done = Stack.v(0);
        UI.Card doneCard = card("Demandes refusées", done);
        p.add(card("En attente", pending));
        p.add(doneCard);
        Runnable[] load = new Runnable[1];
        load[0] = () -> UI.async(() -> bank().listAccounts(token), l -> {
            List<JComponent> a = new ArrayList<>(), b = new ArrayList<>();
            for (AccountInfo acc : l) {
                if (acc.status == AccountStatus.PENDING) {
                    Field note = new Field(null, "Motif du refus (communiqué au client)");
                    Button approve = new Button("Valider", Icons.CHECK, Button.Style.PRIMARY, true);
                    Button reject = new Button("Refuser", Icons.CLOSE, Button.Style.SECONDARY, true);
                    approve.onClick(() -> decideAccount(acc, true, note, approve, load[0]));
                    reject.onClick(() -> decideAccount(acc, false, note, reject, load[0]));
                    JPanel info = Stack.v(3,
                            UI.label(acc.fullName(), 17, Theme.BOLD, Theme.LABEL),
                            UI.caption(I18n.f("Compte n° {0} · demandé le {1}", Format.account(acc.accountNumber),
                                    acc.createdAt.format(Format.DATE_TIME))),
                            UI.label(I18n.f("{0} ans · né(e) le {1} · salaire {2}", acc.age(), acc.birthDate.format(Format.DATE),
                                    Format.money(acc.monthlySalary)), 13, Theme.MEDIUM, Theme.SECONDARY),
                            UI.label(acc.email + " · " + acc.phone + (acc.address == null || acc.address.isEmpty() ? "" : " · " + acc.address),
                                    13, Theme.MEDIUM, Theme.SECONDARY));
                    JPanel row = Stack.v(10, Stack.h(12, new UI.IconBadge(Icons.PERSON, Theme.ORANGE, 38), Stack.flex(info)),
                            Stack.h(8, Stack.flex(note), reject, approve));
                    row.setBorder(new EmptyBorder(10, 0, 10, 0));
                    a.add(row);
                } else if (acc.status == AccountStatus.REJECTED) {
                    JPanel row = Stack.h(12, new UI.IconBadge(Icons.CLOSE, Theme.RED, 34),
                            Stack.flex(Stack.v(2, UI.label(acc.fullName() + " · " + Format.account(acc.accountNumber), 14, Theme.SEMIBOLD, Theme.LABEL),
                                    UI.caption(acc.statusReason == null || acc.statusReason.isEmpty() ? "" : "« " + acc.statusReason + " »"))),
                            UI.label(acc.status.label, 13, Theme.BOLD, Theme.RED_TEXT));
                    row.setBorder(new EmptyBorder(8, 0, 8, 0));
                    b.add(row);
                }
            }
            pending.removeAll();
            pending.add(a.isEmpty() ? UI.empty(Icons.CHECK, "Aucune demande en attente") : UI.separated(a));
            done.removeAll();
            if (!b.isEmpty()) done.add(UI.separated(b));
            doneCard.setVisible(!b.isEmpty());
            p.revalidate();
            p.repaint();
        }, this::fail);
        load[0].run();
        pageEvent = n -> { if (n.kind == Notification.Kind.NEW_ACCOUNT) load[0].run(); };
        return UI.scroll(p);
    }

    /** Le mot de passe provisoire n'est affiché qu'une fois : le serveur n'en garde que le hash. */
    private void showTemporaryPassword(AccountInfo a, String temp) {
        showTemporaryPassword(a, temp, "Compte activé", I18n.f("Remettez ces identifiants à {0}. Le mot de passe est provisoire : "
                + "le client devra le changer à sa première connexion.", a.fullName()));
    }

    private void showTemporaryPassword(AccountInfo a, String temp, String title, String text) {
        JPanel c = Stack.v(14);
        c.add(new UI.IconBadge(Icons.LOCK, Theme.GREEN_TEXT, 52));
        c.add(UI.label(title, 22, Theme.BOLD, Theme.LABEL));
        c.add(new UI.TextBlock(text, 14, Theme.REGULAR, Theme.SECONDARY));
        c.add(UI.separated(java.util.Arrays.asList(
                UI.infoRow("Numéro de compte", Format.account(a.accountNumber)),
                UI.infoRow("Mot de passe provisoire", temp))));
        c.add(UI.caption("Il ne sera plus affiché : notez-le avant de fermer."));
        Button copy = new Button("Copier", Icons.COPY, Button.Style.SECONDARY, false);
        Button done = Button.primary("Terminé");
        c.add(Stack.cols(2, 10, copy, done));
        Sheet s = Sheet.open(frame.getRootPane(), c, 460);
        copy.onClick(() -> {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(temp), null);
            copy.setText("Copié ✓");
        });
        done.onClick(s::close);
    }

    /** Mot de passe oublié ou provisoire perdu : le serveur en génère un nouveau, affiché une seule fois. */
    private void resetPassword(AccountInfo a) {
        Sheet.confirm(frame.getRootPane(), Icons.LOCK, Theme.ORANGE, "Réinitialiser le mot de passe",
                I18n.f("Un nouveau mot de passe provisoire sera généré pour {0}. L'ancien ne fonctionnera plus, le client sera "
                        + "déconnecté partout et son Face ID retiré. Il choisira un nouveau mot de passe à sa prochaine connexion.", a.fullName()),
                "Réinitialiser", false, () ->
                    UI.async(() -> bank().resetPassword(token, a.accountNumber),
                            temp -> showTemporaryPassword(a, temp, "Mot de passe réinitialisé",
                                    I18n.f("Remettez ce mot de passe provisoire à {0}. Il devra le changer à sa prochaine connexion.", a.fullName())),
                            this::fail));
    }

    private void decideAccount(AccountInfo a, boolean approve, Field note, Button b, Runnable reload) {
        if (!approve && note.text().trim().isEmpty()) { note.setError("Indiquez le motif du refus."); return; }
        Sheet.confirm(frame.getRootPane(), approve ? Icons.CHECK : Icons.CLOSE, approve ? Theme.GREEN_TEXT : Theme.RED,
                approve ? "Valider l'ouverture" : "Refuser l'ouverture",
                approve ? I18n.f("Le compte de {0} sera activé et un mot de passe provisoire sera généré pour le client.", a.fullName())
                        : I18n.f("La demande de {0} sera refusée. Le motif lui sera indiqué à sa prochaine tentative de connexion.", a.fullName()),
                approve ? "Valider" : "Refuser", !approve, () -> {
                    b.setBusy(true);
                    UI.async(() -> bank().decideAccount(token, a.accountNumber, approve, note.text()), temp -> {
                        Toast.success(frame.getRootPane(), approve ? "Compte activé" : "Demande refusée");
                        refreshBadge();
                        reload.run();
                        if (temp != null) showTemporaryPassword(a, temp);
                    }, m -> { b.setBusy(false); fail(m); });
                });
    }

    private void decide(WithdrawalRequest w, boolean approve, String note, Button b, Runnable reload) {
        Sheet.confirm(frame.getRootPane(), approve ? Icons.CHECK : Icons.CLOSE, approve ? Theme.GREEN_TEXT : Theme.RED,
                w.deposit ? (approve ? "Valider le versement" : "Refuser le versement")
                        : approve ? "Valider le retrait" : "Refuser le retrait",
                (approve ? w.deposit ? "Vous confirmez avoir reçu " + Format.money(w.amount) + " : le compte de " + w.clientName + " sera crédité."
                        : "Le compte de " + w.clientName + " sera débité de " + Format.money(w.amount) + "."
                        : "La demande de " + w.clientName + " (" + Format.money(w.amount) + ") sera refusée.")
                        + " Le client est prévenu immédiatement.",
                approve ? "Valider" : "Refuser", !approve, () -> {
                    b.setBusy(true);
                    UI.async(() -> { bank().decideWithdrawal(token, w.id, approve, note); return null; }, x -> {
                        Toast.success(frame.getRootPane(), w.deposit ? (approve ? "Versement validé" : "Versement refusé") : approve ? "Retrait validé" : "Retrait refusé");
                        refreshBadge();
                        reload.run();
                    }, m -> { b.setBusy(false); fail(m); });
                });
    }

    // ================================================================== cartes bancaires

    /** Petite image de la carte demandée (gamme + nom du client). */
    private static JComponent cardThumb(Card c, int width) {
        JComponent t = new JComponent() {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.hq(g0);
                int w = getWidth() - 8, h = BankCard.height(w);
                if (!c.held() && c.status != Card.Status.PENDING) g.setComposite(AlphaComposite.SrcOver.derive(0.45f));
                String number = c.maskedNumber == null || c.maskedNumber.isEmpty() ? "••••  ••••  ••••  ••••" : c.maskedNumber;
                BankCard.paint(g, BankCard.of(c.tier), 4, 2, w, h, number, c.clientName, c.expiry == null ? "••/••" : c.expiryText());
                g.dispose();
            }
        };
        Dimension d = new Dimension(width + 8, BankCard.height(width) + 12);
        t.setPreferredSize(d);
        t.setMinimumSize(d);
        t.setMaximumSize(d);
        return t;
    }

    private static Color cardColor(Card c) {
        switch (c.status) {
            case ACTIVE: return Theme.GREEN_TEXT;
            case PENDING: return Theme.ORANGE_TEXT;
            case BLOCKED: case REJECTED: return Theme.RED_TEXT;
            default: return Theme.SECONDARY;
        }
    }

    /** Ligne d'une carte déjà traitée, avec blocage / déblocage par la banque. */
    private JComponent cardRow(Card c, Runnable reload) {
        String when = c.decidedAt != null ? c.decidedAt.format(Format.DATE_TIME) : c.requestedAt.format(Format.DATE_TIME);
        String sub = (c.held() ? c.maskedNumber.replace("••••  ••••  ••••  ", "•••• ") + " · " + I18n.f("expire fin {0}", c.expiryText())
                : I18n.f("Traitée le {0}", when))
                + (c.note == null || c.note.isEmpty() ? "" : " · « " + I18n.tr(c.note) + " »");
        JPanel row = Stack.h(12, cardThumb(c, 92),
                Stack.flex(Stack.v(2, UI.label("Carte " + c.tier.label + " · " + c.clientName, 14, Theme.SEMIBOLD, Theme.LABEL),
                        UI.caption(sub))),
                UI.label(c.status.label, 13, Theme.BOLD, cardColor(c)));
        if (c.held()) {
            boolean blocked = c.status == Card.Status.BLOCKED;
            Button b = new Button(blocked ? "Débloquer" : "Bloquer", blocked ? Icons.CHECK : Icons.LOCK, Button.Style.SECONDARY, true);
            b.onClick(() -> {
                if (blocked) {
                    UI.async(() -> { bank().bankerSetCardBlocked(token, c.id, false, null); return null; }, x -> {
                        Toast.success(frame.getRootPane(), "Carte débloquée");
                        reload.run();
                    }, this::fail);
                } else blockCardSheet(c, reload);
            });
            row.add(b);
        }
        row.setBorder(new EmptyBorder(8, 0, 8, 0));
        return row;
    }

    private void blockCardSheet(Card c, Runnable reload) {
        Field reason = new Field("Motif (communiqué au client)", "Ex. : opération suspecte");
        Button cancel = new Button("Annuler", Button.Style.GHOST);
        Button ok = new Button("Bloquer la carte", Button.Style.DESTRUCTIVE);
        JPanel content = Stack.v(14,
                Stack.h(14, new UI.IconBadge(Icons.LOCK, Theme.RED, 44), UI.label("Bloquer la carte", 19, Theme.BOLD, Theme.LABEL)),
                new UI.TextBlock(I18n.f("La carte {0} de {1} sera bloquée. Le client est prévenu et ne pourra pas la débloquer lui-même.",
                        c.tier.label, c.clientName), 14, Theme.REGULAR, Theme.SECONDARY).maxWidth(380),
                reason, Stack.cols(2, 10, cancel, ok));
        Sheet sh = Sheet.open(frame.getRootPane(), content, 440);
        cancel.onClick(sh::close);
        ok.onClick(() -> {
            ok.setBusy(true);
            UI.async(() -> { bank().bankerSetCardBlocked(token, c.id, true, reason.text()); return null; }, x -> {
                sh.close();
                Toast.success(frame.getRootPane(), "Carte bloquée");
                reload.run();
            }, m -> { ok.setBusy(false); fail(m); });
        });
    }

    private JComponent cardsPage() {
        UI.Page p = new UI.Page(20);
        p.add(header("Demandes de cartes", "Acceptez ou refusez les demandes de cartes bancaires de vos clients"));
        JPanel pending = Stack.v(0, UI.empty(Icons.CREDIT, "Chargement…"));
        JPanel done = Stack.v(0);
        UI.Card doneCard = card("Cartes émises et historique", done);
        p.add(card("En attente", pending));
        p.add(doneCard);
        Runnable[] load = new Runnable[1];
        load[0] = () -> UI.async(() -> bank().listCards(token), l -> {
            List<JComponent> a = new ArrayList<>(), b = new ArrayList<>();
            for (Card c : l) {
                if (c.status != Card.Status.PENDING) { b.add(cardRow(c, load[0])); continue; }
                boolean salaryOk = c.clientSalary + 1e-9 >= c.tier.minSalary;
                boolean balanceOk = c.clientBalance + 1e-9 >= c.tier.annualFee;
                Field note = new Field(null, "Commentaire pour le client (facultatif)");
                Button approve = new Button("Accepter", Icons.CHECK, Button.Style.PRIMARY, true);
                Button reject = new Button("Refuser", Icons.CLOSE, Button.Style.SECONDARY, true);
                approve.setEnabled(balanceOk);
                approve.onClick(() -> decideCard(c, true, note.text(), approve, load[0]));
                reject.onClick(() -> decideCard(c, false, note.text(), reject, load[0]));
                JPanel info = Stack.v(3,
                        UI.label("Carte " + c.tier.label + " · " + c.clientName, 17, Theme.BOLD, Theme.LABEL),
                        UI.caption(I18n.f("Compte n° {0} · demandée le {1}", Format.account(c.accountNumber), c.requestedAt.format(Format.DATE_TIME))),
                        UI.label(I18n.f("Salaire : {0} (minimum {1})", Format.money(c.clientSalary), Format.money(c.tier.minSalary)),
                                13, Theme.MEDIUM, salaryOk ? Theme.SECONDARY : Theme.RED_TEXT),
                        UI.label(I18n.f("Solde : {0} · cotisation : {1}", Format.money(c.clientBalance), Format.money(c.tier.annualFee))
                                + (balanceOk ? "" : " — insuffisant"), 13, Theme.MEDIUM, balanceOk ? Theme.SECONDARY : Theme.RED_TEXT));
                JPanel row = Stack.v(10, Stack.h(16, cardThumb(c, 150), Stack.flex(info)),
                        Stack.h(8, Stack.flex(note), reject, approve));
                row.setBorder(new EmptyBorder(10, 0, 10, 0));
                a.add(row);
            }
            pending.removeAll();
            pending.add(a.isEmpty() ? UI.empty(Icons.CHECK, "Aucune demande en attente") : UI.separated(a));
            done.removeAll();
            if (!b.isEmpty()) done.add(UI.separated(b));
            doneCard.setVisible(!b.isEmpty());
            p.revalidate();
            p.repaint();
        }, this::fail);
        load[0].run();
        pageEvent = n -> { if (n.kind == Notification.Kind.CARD_REQUEST) load[0].run(); };
        return UI.scroll(p);
    }

    private void decideCard(Card c, boolean approve, String note, Button b, Runnable reload) {
        Sheet.confirm(frame.getRootPane(), approve ? Icons.CHECK : Icons.CLOSE, approve ? Theme.GREEN_TEXT : Theme.RED,
                approve ? "Accepter la demande" : "Refuser la demande",
                approve ? I18n.f("La carte {0} de {1} sera émise et la cotisation de {2} débitée de son compte. Le client est prévenu immédiatement.",
                        c.tier.label, c.clientName, Format.money(c.tier.annualFee))
                        : I18n.f("La demande de carte {0} de {1} sera refusée. Le client est prévenu immédiatement.", c.tier.label, c.clientName),
                approve ? "Accepter" : "Refuser", !approve, () -> {
                    b.setBusy(true);
                    UI.async(() -> { bank().decideCard(token, c.id, approve, note); return null; }, x -> {
                        Toast.success(frame.getRootPane(), approve ? "Carte accordée" : "Demande refusée");
                        refreshBadge();
                        reload.run();
                    }, m -> { b.setBusy(false); fail(m); });
                });
    }

    // ================================================================== crédits

    private JComponent creditsPage() {
        JPanel list = Stack.v(0, UI.empty(Icons.PERCENT, "Chargement…"));
        JLabel acc = UI.label("–", 20, Theme.BOLD, Theme.GREEN_TEXT);
        JLabel ref = UI.label("–", 20, Theme.BOLD, Theme.RED_TEXT);
        JLabel vol = UI.label("–", 20, Theme.BOLD, Theme.LABEL);
        UI.Page p = new UI.Page(20);
        p.add(header("Demandes de crédit", "Qard Hassan sans intérêts, évalués automatiquement : âge du client et mensualités ≤ 30 % du salaire"));
        p.add(Stack.cols(3, 14, statL("Accordés", acc), statL("Refusés", ref), statL("Montant accordé", vol)));
        p.add(card(null, list));
        UI.async(() -> bank().listCreditRequests(token), l -> {
            int a = 0, r = 0;
            double v = 0;
            for (CreditRequest c : l) {
                if (c.status == CreditRequest.Status.ACCEPTED) { a++; v += c.amount; } else r++;
            }
            acc.setText(String.valueOf(a));
            ref.setText(String.valueOf(r));
            vol.setText(Format.money(v));
            list.removeAll();
            list.add(l.isEmpty() ? UI.empty(Icons.PERCENT, "Aucune demande") : UI.separated(creditRows(l)));
            list.revalidate();
            list.repaint();
        }, this::fail);
        return UI.scroll(p);
    }

    private static JComponent statL(String k, JLabel v) {
        UI.Card c = new UI.Card(14, 4);
        c.add(UI.caption(k));
        c.add(v);
        return c;
    }

    private static List<JComponent> creditRows(List<CreditRequest> list) {
        List<JComponent> rows = new ArrayList<>();
        for (CreditRequest c : list) {
            boolean ok = c.status == CreditRequest.Status.ACCEPTED;
            UI.IconBadge b = new UI.IconBadge(ok ? Icons.CHECK : Icons.CLOSE, ok ? Theme.GREEN_TEXT : Theme.RED, 34);
            JLabel title = UI.label(c.clientName + " — " + Format.money(c.amount) + " sur " + c.months + " mois", 15, Theme.SEMIBOLD, Theme.LABEL);
            JLabel sub = UI.caption(c.date.format(Format.DATE_TIME) + " · " + Format.account(c.accountNumber) + " · " + c.ageAtRequest
                    + " ans · salaire " + Format.money(c.salary) + " · mensualité " + Format.money(c.monthlyPayment));
            UI.TextBlock reason = new UI.TextBlock(c.reason, 13, Theme.REGULAR, ok ? Theme.GREEN_TEXT : Theme.RED_TEXT);
            JLabel state = UI.label(ok ? "Accordé" : "Refusé", 13, Theme.BOLD, ok ? Theme.GREEN_TEXT : Theme.RED_TEXT);
            JPanel row = Stack.h(12, b, Stack.flex(Stack.v(2, title, sub, reason)), state);
            row.setBorder(new EmptyBorder(10, 0, 10, 0));
            rows.add(row);
        }
        return rows;
    }

    // ================================================================== taux de change

    /** Mizan, assistant IA du banquier : résume, analyse et prépare des décisions que le banquier confirme. */
    private JComponent assistantPage() {
        JPanel page = new JPanel(new BorderLayout(0, 18));
        page.setOpaque(false);
        page.setBorder(new EmptyBorder(28, 36, 28, 36));
        AssistantPanel chat = mizan; // même conversation que la bulle flottante
        Button fresh = new Button("Nouvelle conversation", Icons.PLUS, Button.Style.SECONDARY, true);
        fresh.onClick(chat::reset);
        page.add(Stack.h(12, Stack.flex(header("Mizan", "Votre assistant de travail, propulsé par gpt-oss-120b (Groq)")), fresh), BorderLayout.NORTH);
        UI.Card card = new UI.Card(new BorderLayout(), 16);
        card.add(chat);
        page.add(card, BorderLayout.CENTER);
        SwingUtilities.invokeLater(chat::focusInput);
        return page;
    }

    private JComponent ratesPage() {
        UI.Page p = new UI.Page(20);
        p.add(header("Taux de change", "Les clients voient les nouveaux taux immédiatement"));
        JPanel cards = Stack.cols(2, 16);
        p.add(cards);
        JLabel updated = UI.caption(" ");
        p.add(updated);
        UI.async(() -> bank().getExchangeRates(), r -> {
            updated.setText("Dernière mise à jour : " + r.updatedAt.format(Format.DATE_TIME));
            for (Currency c : new Currency[] {Currency.EUR, Currency.USD}) {
                Field buy = new Field("Achat (DZD)", "").suffix("DA");
                Field sell = new Field("Vente (DZD)", "").suffix("DA");
                buy.setText(String.format(Locale.FRENCH, "%.2f", r.buy(c)));
                sell.setText(String.format(Locale.FRENCH, "%.2f", r.sell(c)));
                Button save = Button.primary("Mettre à jour");
                save.onClick(() -> {
                    double b = Format.parseAmount(buy.text()), s = Format.parseAmount(sell.text());
                    if (Double.isNaN(b) || b <= 0) { buy.setError("Taux invalide."); return; }
                    if (Double.isNaN(s) || s <= 0) { sell.setError("Taux invalide."); return; }
                    save.setBusy(true);
                    UI.async(() -> { bank().setExchangeRate(token, c, b, s); return null; }, x -> {
                        save.setBusy(false);
                        Toast.success(frame.getRootPane(), "Taux " + c + " mis à jour");
                    }, msg -> { save.setBusy(false); fail(msg); });
                });
                cards.add(card("1 " + I18n.tr(c.label) + " (" + c.symbol + ")", Stack.cols(2, 12, buy, sell), save));
            }
            cards.revalidate();
        }, this::fail);
        return UI.scroll(p);
    }

    public static void main(String[] args) {
        Connection.configure(args);
        Theme.install("UstoPay Banquier");
        SwingUtilities.invokeLater(BankerApp::new);
    }
}
