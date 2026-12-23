package com.ebanking.client;

import com.ebanking.common.*;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.function.Supplier;

/** Espace client : barre latérale + pages + notifications en temps réel. */
class ClientShell extends JPanel {

    static final int HOME = 0, ACCOUNTS = 1, CARDS = 2, STATEMENT = 3, CASH = 4, TRANSFER = 5, BENEFICIARIES = 6,
            RATES = 7, CREDIT = 8, MESSAGES = 9, PROFILE = 10, ASSISTANT = 11;

    private final ClientApp app;
    final Session session;
    private final Sidebar sidebar;
    private final PageHost host = new PageHost();
    private final Timer poll;
    private int cashMode = 0;
    private JLabel footerName, footerBalance, liveLabel;
    private final JPanel banner = new JPanel(new BorderLayout());
    private final UI.TextBlock bannerText = new UI.TextBlock(" ", 13, Theme.MEDIUM, Theme.RED_TEXT);
    private LiveListener listener;
    private boolean closed;
    /** Une seule conversation avec Mizan par session : la page Mizan et la bulle flottante l'affichent tour à tour. */
    final AssistantPanel mizan;
    private final MizanDock dock;

    ClientShell(ClientApp app, Session session) { this(app, session, HOME); }

    ClientShell(ClientApp app, Session session, int firstPage) {
        super(new BorderLayout());
        this.app = app;
        this.session = session;
        setOpaque(false);
        session.onExpired = () -> {
            Toast.error(this, "Session expirée, reconnectez-vous.");
            logout(false);
        };

        sidebar = new Sidebar(app.topInset, Sidebar.brand("UstoPay", "Espace client"), footer());
        sidebar.add(Icons.HOME, "Accueil");
        sidebar.add(Icons.WALLET, "Mes comptes");
        sidebar.add(Icons.CREDIT, "Mes cartes");
        sidebar.add(Icons.LIST, "Relevé de compte");
        sidebar.add(Icons.UPDOWN, "Versement / Retrait");
        sidebar.add(Icons.TRANSFER, "Virement");
        sidebar.add(Icons.STAR, "Bénéficiaires");
        sidebar.add(Icons.CURRENCY, "Taux de change");
        sidebar.add(Icons.PERCENT, "Crédit");
        sidebar.add(Icons.CHAT, "Messagerie");
        sidebar.add(Icons.PERSON, "Profil");
        sidebar.add(Icons.MIZAN, "Mizan");
        mizan = new AssistantPanel(new AssistantPanel.Backend() {
            // [RMI] chaque message est un appel distant ; c'est le serveur qui interroge le modèle d'IA
            public AssistantReply ask(String text) throws Exception { return session.bank().askAssistant(session.token, text); }
            public String answer(long id, boolean confirm, String password) throws Exception { return session.bank().answerAssistantAction(session.token, id, confirm, password); }
            public void reset() throws Exception { session.bank().resetAssistant(session.token); }
        }, "Bonjour ! Je suis Mizan, votre assistant UstoPay. Je peux consulter vos comptes, expliquer vos opérations et préparer "
                + "des virements, changes, demandes de crédit ou de carte — vous confirmez toujours avant que quoi que ce soit soit fait.",
                new String[] {"Quel est mon solde ?", "Mes 5 dernières opérations", "Combien puis-je emprunter sur 24 mois ?", "Quelle carte me conseilles-tu ?"},
                session::refresh);
        dock = new MizanDock(this, mizan, "Votre conseiller virtuel");
        sidebar.onSelect(this::navigate);

        // Bandeau affiché quand la banque a bloqué le compte.
        banner.setOpaque(false);
        banner.setBorder(new EmptyBorder(app.topInset + 12, 36, 0, 36));
        JPanel pill = new JPanel(new BorderLayout(10, 0)) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.hq(g0);
                g.setColor(Theme.alpha(Theme.RED, 0.10));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
                g.dispose();
            }
        };
        pill.setOpaque(false);
        pill.setBorder(new EmptyBorder(10, 12, 10, 14));
        pill.add(new UI.IconBadge(Icons.LOCK, Theme.RED, 28), BorderLayout.LINE_START);
        pill.add(bannerText, BorderLayout.CENTER);
        banner.add(pill);
        banner.setVisible(false);

        JPanel center = new JPanel(new BorderLayout());
        center.setOpaque(false);
        center.add(banner, BorderLayout.NORTH);
        center.add(host, BorderLayout.CENTER);
        add(sidebar, BorderLayout.LINE_START);
        add(center, BorderLayout.CENTER);

        session.onAccountPermanent(a -> {
            footerName.setText(a.fullName());
            footerBalance.setText(Format.money(a.balance));
            updateBanner(a);
        });
        updateBanner(session.account);
        sidebar.select(firstPage);

        // Filet de sécurité : interrogation périodique (5 s sans temps réel, 30 s avec).
        poll = new Timer(5000, e -> {
            if (!isDisplayable()) { ((Timer) e.getSource()).stop(); return; }
            UI.async(() -> session.bank().unreadMessages(session.token),
                    n -> sidebar.setBadge(MESSAGES, sidebar.getSelected() == MESSAGES ? 0 : n),
                    session::handleError);
            double before = session.account.balance;
            UI.async(() -> session.bank().getAccount(session.token), a -> {
                if (a.balance != before || a.status != session.account.status) session.refresh();
            }, msg -> { });
        });
        poll.setInitialDelay(800);
        poll.start();
        subscribe();

        // Première connexion : le guide de découverte démarre une fois la fenêtre affichée.
        if (!session.account.guideSeen) {
            Timer t = new Timer(700, e -> { if (isShowing() && !closed) startGuide(); });
            t.setRepeats(false);
            t.start();
        }
    }

    // ------------------------------------------------------------------ guide de découverte

    /** Visite guidée de l'application, section par section (aussi depuis Profil → « Revoir le guide »). */
    void startGuide() {
        int back = sidebar.getSelected();
        java.util.List<Guide.Step> steps = new java.util.ArrayList<>();
        steps.add(new Guide.Step(Icons.SPARKLE, "Bienvenue sur UstoPay",
                "Bonjour " + session.account.firstName + " ! Ce petit guide vous présente l'application en une minute. "
                        + "Vous pouvez le passer à tout moment et le revoir depuis votre profil.", null, null));
        step(steps, HOME, Icons.HOME, "Accueil",
                "Le résumé de votre compte : votre solde, vos dernières opérations et des raccourcis vers les actions courantes.");
        step(steps, ACCOUNTS, Icons.WALLET, "Mes comptes",
                "Votre compte courant en dinars et vos comptes en euros et en dollars. C'est ici que vous changez de l'argent d'une devise à l'autre.");
        step(steps, CARDS, Icons.CREDIT, "Mes cartes",
                "Demandez une carte bancaire, bloquez-la en un clic en cas de doute et réglez ses plafonds.");
        step(steps, STATEMENT, Icons.LIST, "Relevé de compte",
                "L'historique de toutes vos opérations, que vous pouvez exporter.");
        step(steps, CASH, Icons.UPDOWN, "Versement / Retrait",
                "Déposez ou retirez de l'argent. Les retraits importants sont validés par votre conseiller.");
        step(steps, TRANSFER, Icons.TRANSFER, "Virement",
                "Envoyez de l'argent vers un autre compte UstoPay. Le nom du bénéficiaire est vérifié avant l'envoi.");
        step(steps, BENEFICIARIES, Icons.STAR, "Bénéficiaires",
                "Enregistrez les comptes que vous utilisez souvent et programmez des virements mensuels automatiques.");
        step(steps, RATES, Icons.CURRENCY, "Taux de change",
                "Les cours d'achat et de vente de l'euro et du dollar, fixés par la banque.");
        step(steps, CREDIT, Icons.PERCENT, "Crédit",
                "Simulez et demandez un financement Qard Hassan, sans intérêts, avec une réponse immédiate.");
        step(steps, MESSAGES, Icons.CHAT, "Messagerie",
                "Écrivez à votre conseiller. Un badge vous signale ses nouveaux messages.");
        step(steps, PROFILE, Icons.PERSON, "Profil",
                "Vos coordonnées, votre mot de passe, la langue et le thème de l'application. Vous pourrez y revoir ce guide.");
        step(steps, ASSISTANT, Icons.MIZAN, "Mizan",
                "Mizan est votre assistant : posez-lui vos questions en langage naturel, il consulte vos comptes et prépare vos opérations. "
                        + "Le bouton rond en bas de l'écran l'ouvre depuis n'importe quelle page. Rien ne se fait sans votre confirmation.");
        steps.add(new Guide.Step(Icons.LOCK, "Votre sécurité",
                "Chaque opération d'argent vous demande votre mot de passe. Après 5 erreurs, le compte est bloqué 60 secondes. "
                        + "Ne communiquez jamais votre mot de passe, même à votre conseiller.",
                null, () -> sidebar.select(HOME)));
        Guide.start(this, steps, () -> {
            if (back != HOME && back >= 0) sidebar.select(back);
            if (!session.account.guideSeen) {
                session.account.guideSeen = true;
                // [RMI] le serveur retient que ce client a vu le guide (valable sur tous ses appareils)
                UI.async(() -> { session.bank().markGuideSeen(session.token); return null; }, v -> { }, m -> { });
            }
        });
    }

    private void step(java.util.List<Guide.Step> steps, int page, Icons icon, String title, String text) {
        steps.add(new Guide.Step(icon, title, text, () -> sidebar.item(page), () -> sidebar.select(page)));
    }

    // ------------------------------------------------------------------ temps réel (rappel RMI)

    /** Exporte un objet distant et l'enregistre auprès du serveur, qui l'appellera à chaque événement. */
    private void subscribe() {
        UI.async(() -> {
            // [RMI] Le client exporte son propre objet distant : il devient un petit serveur RMI.
            LiveListener l = new LiveListener(n -> SwingUtilities.invokeLater(() -> onEvent(n)));
            try {
                // [RMI] l est passé en paramètre : RMI envoie son stub au serveur, qui pourra l'appeler.
                session.bank().subscribe(session.token, l);
            } catch (Exception e) {
                l.close();
                throw e;
            }
            return l;
        }, l -> {
            if (closed) { l.close(); return; }
            listener = l;
            session.live = true;
            poll.setDelay(30_000);
            liveLabel.setText("● Temps réel");
            liveLabel.setForeground(Theme.GREEN_TEXT);
            liveLabel.setToolTipText("Notifications poussées par le serveur (rappel RMI)");
        }, msg -> {
            liveLabel.setText("○ Actualisation périodique");
            liveLabel.setToolTipText("Rappel RMI impossible : " + msg);
        });
    }

    private void onEvent(Notification n) {
        if (closed) return;
        Icons icon;
        Color tint = n.warning ? Theme.RED : Theme.ACCENT;
        switch (n.kind) {
            case TRANSFER_IN: icon = Icons.IN; tint = Theme.GREEN; break;
            case MESSAGE: icon = Icons.CHAT; break;
            case ACCOUNT_STATUS: icon = Icons.LOCK; if (!n.warning) tint = Theme.GREEN; break;
            case INSTALLMENT: case CREDIT: icon = Icons.PERCENT; break;
            case STANDING_ORDER: icon = Icons.REPEAT; break;
            case WITHDRAWAL: case COUNTER: icon = Icons.UPDOWN; if (!n.warning) tint = Theme.GREEN; break;
            case RATES: icon = Icons.CURRENCY; break;
            case CARD: icon = Icons.CREDIT; if (!n.warning) tint = Theme.GREEN; break;
            default: icon = Icons.BELL;
        }
        if (n.kind == Notification.Kind.MESSAGE && sidebar.getSelected() == MESSAGES) {
            session.fire(n); // la conversation est affichée : pas de bandeau, le message apparaît
            return;
        }
        Toast.notify(this, n.title, n.text, icon, tint);
        if (n.kind == Notification.Kind.MESSAGE) {
            UI.async(() -> session.bank().unreadMessages(session.token), c -> sidebar.setBadge(MESSAGES, c), m -> { });
        }
        if (n.kind == Notification.Kind.ACCOUNT_STATUS && n.text.contains("clôturé")) {
            Timer t = new Timer(2500, e -> logout(false));
            t.setRepeats(false);
            t.start();
            return;
        }
        if (n.kind != Notification.Kind.RATES && n.kind != Notification.Kind.MESSAGE) session.refresh();
        session.fire(n);
    }

    private void updateBanner(AccountInfo a) {
        boolean frozen = a.frozen();
        if (frozen) bannerText.setText("Votre compte est bloqué par la banque"
                + (a.statusReason == null || a.statusReason.isEmpty() ? "" : " (motif : " + a.statusReason + ")")
                + ". Consultation possible, aucun mouvement d'argent autorisé. Contactez votre conseiller.");
        if (banner.isVisible() != frozen) {
            banner.setVisible(frozen);
            revalidate();
        }
    }

    private JComponent footer() {
        footerName = UI.label(session.account.fullName(), 13, Theme.SEMIBOLD, Theme.LABEL);
        footerBalance = UI.label(Format.money(session.account.balance), 12, Theme.REGULAR, Theme.SECONDARY);
        liveLabel = UI.label("○ Connexion…", 11, Theme.MEDIUM, Theme.TERTIARY);
        Button out = new Button(null, Icons.LOGOUT, Button.Style.GHOST, true);
        out.setToolTipText("Se déconnecter");
        out.onClick(() -> logout(true));
        JPanel p = Stack.h(10, new UI.IconBadge(Icons.PERSON, Theme.ACCENT, 34),
                Stack.flex(Stack.v(1, footerName, footerBalance, liveLabel)), out);
        p.setBorder(new EmptyBorder(10, 6, 0, 0));
        return p;
    }

    int currentPage() { return sidebar.getSelected(); }

    /** Remplacée par une nouvelle coque (changement de langue / thème) : la session reste ouverte. */
    void detach() {
        if (closed) return;
        closed = true;
        poll.stop();
        LiveListener l = listener;
        listener = null;
        if (l != null) l.close();
        session.clearAll();
    }

    void logout(boolean callServer) {
        if (closed) return;
        closed = true;
        poll.stop();
        LiveListener l = listener;
        listener = null;
        if (l != null) l.close();
        if (callServer) UI.async(() -> { session.bank().logout(session.token); return null; }, x -> { }, m -> { });
        app.showLogin(session.account.accountNumber);
    }

    /** Navigation depuis une page (boutons d'action rapide). */
    void go(int page) { sidebar.select(page); }

    void goCash(int mode) {
        cashMode = mode;
        if (sidebar.getSelected() == CASH) navigate(CASH); else sidebar.select(CASH);
    }

    /** Ouvre la page Virement avec le compte bénéficiaire pré-rempli. */
    void goTransfer(String account) {
        session.transferTo = account;
        if (sidebar.getSelected() == TRANSFER) navigate(TRANSFER); else sidebar.select(TRANSFER);
    }

    private int lastPage = -1;

    private void navigate(int page) {
        Supplier<JComponent> build;
        switch (page) {
            case ACCOUNTS: build = () -> new AccountsPage(this); break;
            case CARDS: build = () -> new CardsPage(this); break;
            case STATEMENT: build = () -> new StatementPage(this); break;
            case CASH: build = () -> new CashPage(this, cashMode); break;
            case TRANSFER: build = () -> new TransferPage(this); break;
            case BENEFICIARIES: build = () -> new BeneficiariesPage(this); break;
            case RATES: build = () -> new RatesPage(this); break;
            case CREDIT: build = () -> new CreditPage(this); break;
            case MESSAGES: build = () -> new MessagesPage(this); sidebar.setBadge(MESSAGES, 0); break;
            case PROFILE: build = () -> new ProfilePage(this); break;
            case ASSISTANT: build = () -> new AssistantPage(this); break;
            default: build = () -> new HomePage(this);
        }
        session.clearPageListeners();
        JComponent next = build.get();
        cashMode = 0;
        session.transferTo = null;
        int dir = lastPage < 0 ? 0 : Integer.signum(page - lastPage);
        lastPage = page;
        dock.setButtonVisible(page != ASSISTANT);
        host.show(next, dir);
    }

    // ------------------------------------------------------------------ aides communes aux pages

    /** En-tête de page : grand titre + sous-titre + action optionnelle à droite. */
    static JComponent header(String title, String subtitle, JComponent action) {
        JPanel text = Stack.v(4, UI.title(title));
        if (subtitle != null) text.add(UI.caption(subtitle));
        if (action == null) return text;
        return Stack.h(12, Stack.flex(text), action);
    }

    /** Page défilante standard. */
    static JScrollPane page(Component... sections) {
        UI.Page p = new UI.Page(20);
        for (Component c : sections) p.add(c);
        return UI.scroll(p);
    }

    static JComponent section(String title, Component... content) {
        UI.Card c = new UI.Card(20, 12);
        if (title != null) c.add(UI.heading(title));
        for (Component x : content) c.add(x);
        return c;
    }

    /** Ligne « titre + action » en tête de carte. */
    static JComponent titled(String title, JComponent action) {
        return Stack.h(8, Stack.flex(UI.heading(title)), action);
    }

    void ok(String msg) { Toast.success(this, msg); }

    /** Langue ou thème modifiés depuis la page Profil. */
    void restyle() { app.restyle(); }

    void fail(String msg) { if (!session.handleError(msg)) Toast.error(this, msg); }
}
