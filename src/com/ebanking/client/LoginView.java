package com.ebanking.client;

import com.ebanking.common.*;
import com.ebanking.ui.*;
import com.ebanking.ui.Button;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeParseException;

/** Écran d'accueil : connexion ou ouverture d'un compte en ligne (fonctionnalité 1). */
class LoginView extends JPanel {

    private final ClientApp app;
    private final PageHost forms = new PageHost();
    private final Segmented tabs = new Segmented(0, "Se connecter", "Ouvrir un compte");
    private JComponent loginForm;
    private Field loginAccount;

    private final String prefill;

    /** Numéro saisi (pour le conserver quand l'interface est reconstruite). */
    String prefill() {
        String d = loginAccount == null ? "" : Format.digits(loginAccount.text());
        return d.isEmpty() ? prefill : d;
    }

    LoginView(ClientApp app, String prefill) {
        super(new GridLayout(1, 2));
        this.app = app;
        this.prefill = prefill;
        setOpaque(false);
        add(new BrandPanel());

        JPanel right = new JPanel(new BorderLayout());
        right.setOpaque(false);
        JPanel head = Stack.v(18);
        head.setBorder(new EmptyBorder(app.topInset + 16, 56, 0, 56));
        tabs.setPreferredSize(new Dimension(340, 34));
        // langue et thème sur leur propre ligne : les onglets gardent toute la largeur, quelle que soit la langue
        JPanel prefsRow = new JPanel(new BorderLayout());
        prefsRow.setOpaque(false);
        prefsRow.add(PrefsPanel.quick(() -> app.restyle()), BorderLayout.LINE_END);
        JPanel tabRow = new JPanel(new BorderLayout());
        tabRow.setOpaque(false);
        tabRow.add(tabs, BorderLayout.LINE_START);
        head.add(prefsRow);
        head.add(tabRow);
        right.add(head, BorderLayout.NORTH);
        right.add(forms, BorderLayout.CENTER);
        add(right);

        loginForm = buildLogin(prefill);
        JComponent register = UI.scroll(buildRegister());
        forms.show(loginForm, 0);
        tabs.onChange(i -> forms.show(i == 0 ? loginForm : register, i == 0 ? -1 : 1));
        // focus sur le premier champ utile (mot de passe si le numéro est déjà rempli)
        SwingUtilities.invokeLater(() -> ((Field) loginForm.getClientProperty(prefill == null ? "acc" : "pwd")).focus());
    }

    // ------------------------------------------------------------------ connexion

    private JComponent buildLogin(String prefill) {
        UI.Page p = new UI.Page(16);
        p.setBorder(new EmptyBorder(32, 56, 40, 56));
        p.add(UI.title("Bon retour"));
        p.add(UI.paragraph("Connectez-vous avec votre numéro de compte à 14 chiffres et votre mot de passe."));
        p.add(Stack.gap(4));

        loginAccount = new Field("Numéro de compte", "0000 0000 0000 00");
        if (prefill != null) loginAccount.setText(Format.account(prefill));
        Field pwd = new Field("Mot de passe", "Votre mot de passe", true);
        p.add(loginAccount);
        p.add(pwd);
        JLabel error = UI.label(" ", 13, Theme.MEDIUM, Theme.RED_TEXT);
        p.add(error);

        Button go = Button.primary("Se connecter");
        p.add(go);
        p.add(UI.caption("Serveur : " + Connection.address()));

        Runnable submit = () -> {
            String acc = Format.digits(loginAccount.text());
            String pw = pwd.text();
            if (acc.length() != 14) { loginAccount.setError("Le numéro doit comporter 14 chiffres."); loginAccount.focus(); return; }
            if (pw.isEmpty()) { pwd.setError("Saisissez votre mot de passe."); pwd.focus(); return; }
            error.setText(" ");
            go.setBusy(true);
            UI.async(() -> {
                BankService b = Connection.get();
                String token = b.login(acc, pw);
                return new Session(token, b.getAccount(token));
            }, s -> {
                go.setBusy(false);
                // Première connexion avec le mot de passe provisoire du banquier : changement obligatoire.
                if (s.account.mustChangePassword) askNewPassword(s, pw);
                else app.showDashboard(s);
            }, msg -> {
                go.setBusy(false);
                error.setText(msg);
                pwd.setText("");
                pwd.focus();
            });
        };
        go.onClick(submit);
        loginAccount.onEnter(pwd::focus);
        ((JTextField) pwd.input()).addActionListener(e -> submit.run());

        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.add(p, BorderLayout.NORTH);
        wrap.putClientProperty("acc", loginAccount);
        wrap.putClientProperty("pwd", pwd);
        return wrap;
    }

    // ------------------------------------------------------------------ ouverture de compte

    private JComponent buildRegister() {
        UI.Page p = new UI.Page(14);
        p.setBorder(new EmptyBorder(32, 56, 40, 56));
        p.add(UI.title("Ouvrir un compte"));
        p.add(UI.paragraph("Quelques informations suffisent. Un numéro de compte unique à 14 chiffres vous sera attribué immédiatement."));
        p.add(Stack.gap(4));

        Field first = new Field("Prénom", "Amine").validator(v -> v.isEmpty() ? "Obligatoire." : null);
        Field last = new Field("Nom", "Benali").validator(v -> v.isEmpty() ? "Obligatoire." : null);
        Field birth = new Field("Date de naissance", "jj/mm/aaaa").validator(LoginView::checkBirth);
        Field phone = new Field("Téléphone", "0550 12 34 56")
                .validator(v -> Format.digits(v).length() < 9 || Format.digits(v).length() > 13 ? "Numéro invalide." : null);
        Field email = new Field("E-mail", "nom@exemple.dz")
                .validator(v -> v.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") ? null : "Adresse e-mail invalide.");
        Field address = new Field("Adresse", "Rue, ville");
        Field salary = new Field("Salaire mensuel net", "0,00").suffix("DA")
                .helper("Utilisé pour évaluer vos demandes de crédit (mensualités ≤ 30 %).")
                .validator(v -> Double.isNaN(Format.parseAmount(v)) ? "Montant invalide." : null);

        p.add(Stack.cols(2, 14, first, last));
        p.add(Stack.cols(2, 14, birth, phone));
        p.add(email);
        p.add(address);
        p.add(salary);
        p.add(UI.caption("Votre conseiller vous remettra un mot de passe provisoire après validation de votre demande."));
        JLabel error = UI.label(" ", 13, Theme.MEDIUM, Theme.RED_TEXT);
        p.add(error);
        Button create = Button.primary("Ouvrir mon compte");
        p.add(create);

        create.onClick(() -> {
            boolean ok = true;
            for (Field f : new Field[] {first, last, birth, phone, email, salary}) {
                if (f.text().isEmpty() && f != salary) { f.setError("Obligatoire."); ok = false; }
                else if (!f.validateNow()) ok = false;
            }
            if (!ok) { error.setText("Veuillez corriger les champs signalés."); return; }
            error.setText(" ");
            RegistrationData d = new RegistrationData();
            d.firstName = first.text();
            d.lastName = last.text();
            d.birthDate = parseDate(birth.text());
            d.phone = phone.text();
            d.email = email.text();
            d.address = address.text();
            d.monthlySalary = salary.text().isEmpty() ? 0 : Format.parseAmount(salary.text());
            create.setBusy(true);
            UI.async(() -> Connection.get().openAccount(d), number -> {
                create.setBusy(false);
                showCreated(number, d.firstName);
            }, msg -> {
                create.setBusy(false);
                error.setText(msg);
            });
        });
        return p;
    }

    /** Feuille de confirmation avec le numéro de compte attribué par le serveur. */
    private void showCreated(String number, String firstName) {
        JPanel c = Stack.v(14);
        c.add(new UI.IconBadge(Icons.CALENDAR, Theme.ORANGE, 52));
        c.add(UI.label("Demande envoyée, " + firstName + " !", 22, Theme.BOLD, Theme.LABEL));
        c.add(new UI.TextBlock("Un conseiller va examiner votre demande. Une fois validée, il vous remettra un mot de passe provisoire "
                + "que vous changerez à votre première connexion. Notez votre numéro de compte, il vous servira d'identifiant.",
                14, Theme.REGULAR, Theme.SECONDARY));
        JLabel num = UI.label(Format.account(number), 28, Theme.BOLD, Theme.ACCENT);
        num.setHorizontalAlignment(SwingConstants.CENTER);
        num.setBorder(new EmptyBorder(14, 0, 14, 0));
        JPanel numBox = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.hq(g0);
                g.setColor(Theme.alpha(Theme.ACCENT, 0.08));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 20, 20);
                g.dispose();
            }
        };
        numBox.setOpaque(false);
        numBox.add(num);
        c.add(numBox);
        Button copy = new Button("Copier", Icons.COPY, Button.Style.SECONDARY, false);
        Button login = Button.primary("Compris");
        c.add(Stack.cols(2, 10, copy, login));
        Sheet s = Sheet.open(this, c, 460);
        copy.onClick(() -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(number), null);
            copy.setText("Copié ✓");
        });
        login.onClick(() -> { s.close(); app.showLogin(number); });
        s.onCancel(() -> app.showLogin(number));
    }

    /** Feuille obligatoire : remplacer le mot de passe provisoire avant d'accéder au compte. */
    private void askNewPassword(Session session, String temporary) {
        JPanel c = Stack.v(14);
        c.add(new UI.IconBadge(Icons.LOCK, Theme.ACCENT, 52));
        c.add(UI.label("Choisissez votre mot de passe", 22, Theme.BOLD, Theme.LABEL));
        c.add(new UI.TextBlock("Vous utilisez le mot de passe provisoire donné par votre conseiller. "
                + "Pour votre sécurité, remplacez-le par un mot de passe personnel.", 14, Theme.REGULAR, Theme.SECONDARY));
        Field pw1 = new Field("Nouveau mot de passe", "6 caractères minimum", true)
                .helper("Au moins 6 caractères, avec une lettre et un chiffre.")
                .validator(LoginView::checkPassword);
        Field pw2 = new Field("Confirmer le mot de passe", "Retapez-le", true);
        pw2.validator(v -> v.equals(pw1.text()) ? null : "Les mots de passe ne correspondent pas.");
        c.add(pw1);
        c.add(pw2);
        JLabel error = UI.label(" ", 13, Theme.MEDIUM, Theme.RED_TEXT);
        c.add(error);
        Button cancel = new Button("Annuler", Button.Style.SECONDARY);
        Button save = Button.primary("Enregistrer");
        c.add(Stack.cols(2, 10, cancel, save));
        Sheet sheet = Sheet.open(this, c, 460);
        // Annuler = se déconnecter : le compte reste inaccessible tant que le mot de passe n'est pas changé.
        Runnable logout = () -> UI.async(() -> { session.bank().logout(session.token); return null; }, x -> {}, m -> {});
        sheet.onCancel(logout);
        cancel.onClick(() -> { sheet.close(); logout.run(); });
        Runnable submit = () -> {
            if (!pw1.validateNow() || !pw2.validateNow()) return;
            error.setText(" ");
            save.setBusy(true);
            UI.async(() -> {
                session.bank().changePassword(session.token, temporary, pw1.text());
                return session.bank().getAccount(session.token);
            }, acc -> {
                sheet.close();
                session.account = acc;
                app.showDashboard(session);
                Toast.success(app.frame().getRootPane(), "Mot de passe enregistré");
            }, msg -> { save.setBusy(false); error.setText(msg); });
        };
        save.onClick(submit);
        pw1.onEnter(pw2::focus);
        pw2.onEnter(submit);
        SwingUtilities.invokeLater(pw1::focus);
    }

    static LocalDate parseDate(String s) {
        try {
            return LocalDate.parse(s.trim().replace('-', '/').replace('.', '/'), Format.DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String checkBirth(String v) {
        LocalDate d = parseDate(v);
        if (d == null) return "Format attendu : jj/mm/aaaa.";
        int age = Period.between(d, LocalDate.now()).getYears();
        if (d.isAfter(LocalDate.now()) || age > 120) return "Date invalide.";
        if (age < 18) return "Il faut avoir au moins 18 ans.";
        return null;
    }

    private static String checkPassword(String v) {
        if (v.length() < 6) return "6 caractères minimum.";
        if (!v.matches(".*\\d.*") || !v.matches(".*\\p{L}.*")) return "Ajoutez au moins une lettre et un chiffre.";
        return null;
    }

    // ------------------------------------------------------------------ panneau de marque

    private class BrandPanel extends JComponent {
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int w = getWidth(), h = getHeight();
            // fond, logo et titre : dessinés une fois dans une image (redessinés seulement si la taille change)
            g.drawImage(background(w, h), 0, 0, w, h, null);
            int x = 56;

            // pile de cartes : la carte de devant change toutes les quelques secondes
            int cw = Math.min(380, w - 140), ch = BankCard.height(cw);
            int cx = (w - cw) / 2 + 24, cy = h / 2 - ch / 2 - 40;
            paintStack(g, cx, cy, cw, ch);

            g.setColor(Color.WHITE);
            g.setFont(Theme.font(30, Theme.BOLD));
            int ty = cy + ch + 90;
            text(g, I18n.tr("Votre banque,"), x, ty, w);
            text(g, I18n.tr("à portée de clic."), x, ty + 36, w);
            g.setFont(Theme.font(15, Theme.REGULAR));
            g.setColor(new Color(255, 255, 255, 210));
            text(g, I18n.tr("Solde, virements, change et crédit — en temps réel."), x, ty + 70, w);
            g.dispose();
        }

        private java.awt.image.BufferedImage bg;
        private final java.util.Map<BankCard.Tier, java.awt.image.BufferedImage> cards = new java.util.EnumMap<>(BankCard.Tier.class);
        private int cardsW = -1, pad;

        private double deviceScale() {
            GraphicsConfiguration gc = getGraphicsConfiguration();
            return gc == null ? 1 : gc.getDefaultTransform().getScaleX();
        }

        private java.awt.image.BufferedImage newImage(int w, int h, double sc) {
            int pw = (int) Math.ceil(w * sc), ph = (int) Math.ceil(h * sc);
            GraphicsConfiguration gc = getGraphicsConfiguration();
            return gc != null ? gc.createCompatibleImage(pw, ph, Transparency.TRANSLUCENT)
                    : new java.awt.image.BufferedImage(pw, ph, java.awt.image.BufferedImage.TYPE_INT_ARGB_PRE);
        }

        private java.awt.image.BufferedImage background(int w, int h) {
            double sc = deviceScale();
            if (bg != null && bg.getWidth() == (int) Math.ceil(w * sc) && bg.getHeight() == (int) Math.ceil(h * sc)) return bg;
            bg = newImage(w, h, sc);
            Graphics2D g = Theme.hq(bg.createGraphics());
            g.scale(sc, sc);
            g.setPaint(new GradientPaint(0, 0, Theme.GRADIENT_A, w, h, Theme.GRADIENT_B));
            g.fillRect(0, 0, w, h);
            g.setColor(new Color(255, 255, 255, 18));
            g.fillOval(w - 260, -140, 520, 520);
            g.setColor(new Color(255, 255, 255, 12));
            g.fillOval(-180, h - 300, 480, 480);
            int x = 56, y = app.topInset + 40;
            Brand.paint(g, Settings.x(x, 60, w), y, 60);
            g.setColor(Color.WHITE);
            g.setFont(Theme.font(22, Theme.BOLD));
            text(g, Brand.NAME, x + 74, y + 29, w);
            g.setColor(new Color(255, 255, 255, 190));
            g.setFont(Theme.font(13, Theme.REGULAR));
            text(g, I18n.tr("USTOMB · Banque en ligne"), x + 74, y + 48, w);
            g.dispose();
            return bg;
        }

        /** Carte (ombre comprise) dessinée une fois à la résolution de l'écran, puis seulement tournée et déplacée. */
        private java.awt.image.BufferedImage card(BankCard.Tier t, int w, int h) {
            if (w != cardsW) { cards.clear(); cardsW = w; }
            return cards.computeIfAbsent(t, k -> {
                float u = w / 380f;
                pad = Math.round(22 * u) + Math.round(6 * u) + 4; // place pour l'ombre
                double sc = deviceScale() * 1.25; // un peu plus fin que l'écran : reste net une fois tourné
                java.awt.image.BufferedImage img = newImage(w + 2 * pad, h + 2 * pad, sc);
                Graphics2D g = img.createGraphics();
                g.scale(sc, sc);
                BankCard.paint(g, k, pad, pad, w, h);
                g.dispose();
                return img;
            });
        }

        @Override public void invalidate() { super.invalidate(); bg = null; }

        private final BankCard.Tier[] order = {BankCard.Tier.PLATINUM, BankCard.Tier.GOLD, BankCard.Tier.BLACK, BankCard.Tier.CLASSIC};
        private float progress; // 0 → 1 pendant le passage de la carte de devant vers l'arrière
        private final Timer cycle = new Timer(3800, e -> next());
        private Timer anim;

        BrandPanel() {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Nos cartes : Classic, Gold, Platinum et Black");
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mousePressed(java.awt.event.MouseEvent e) { cycle.restart(); next(); }
            });
        }

        @Override public void addNotify() { super.addNotify(); cycle.start(); }
        @Override public void removeNotify() { cycle.stop(); if (anim != null) anim.stop(); super.removeNotify(); }

        private void next() {
            if (anim != null && anim.isRunning()) return;
            long start = System.nanoTime();
            anim = new Timer(8, null); // ≈ 120 images/s (le dessin ne fait plus que recopier des images)
            anim.addActionListener(e -> {
                float t = Math.min(1f, (System.nanoTime() - start) / 650e6f);
                progress = t < 0.5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2; // ease in-out
                if (t >= 1f) {
                    anim.stop();
                    progress = 0;
                    BankCard.Tier first = order[0];
                    System.arraycopy(order, 1, order, 0, order.length - 1);
                    order[order.length - 1] = first;
                }
                repaint();
            });
            anim.start();
        }

        /** Position d'une carte dans la pile (0 = devant), valeurs fractionnaires pendant l'animation. */
        private void place(Graphics2D g, BankCard.Tier t, float slot, float alpha, float dx, int x, int y, int w, int h) {
            Graphics2D c = (Graphics2D) g.create();
            float rot = -5 - 5.5f * slot, sc = 1 - 0.05f * slot;
            c.translate(dx - 30 * slot, -22 * slot);
            c.rotate(Math.toRadians(rot), x + w / 2.0, y + h / 2.0);
            c.translate(x + w / 2.0, y + h / 2.0);
            c.scale(sc, sc);
            c.translate(-(x + w / 2.0), -(y + h / 2.0));
            c.setComposite(AlphaComposite.SrcOver.derive(Math.max(0f, Math.min(1f, alpha))));
            c.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            java.awt.image.BufferedImage img = card(t, w, h);
            c.drawImage(img, x - pad, y - pad, w + 2 * pad, h + 2 * pad, null);
            // les cartes du fond sont légèrement voilées
            if (slot > 0.01f) {
                c.setColor(new Color(10, 20, 60, Math.round(Math.min(1f, slot * 0.22f) * 255)));
                int r = Math.round(w * 0.055f) * 2;
                c.fillRoundRect(x, y, w, h, r, r);
            }
            c.dispose();
        }

        private float backAlpha(float slot) { return 1f - 0.12f * Math.max(0, slot - 1); }

        private void paintStack(Graphics2D g, int x, int y, int w, int h) {
            int n = order.length;
            float p = progress;
            // la carte de devant glisse vers la droite et disparaît, puis réapparaît au fond
            // reparaît au fond avec l'opacité exacte de cette place (sinon saut à la fin de l'animation)
            if (p >= 0.5f) place(g, order[0], n - 1, (p - 0.5f) * 2 * backAlpha(n - 1), 0, x, y, w, h);
            for (int k = n - 1; k >= 1; k--) {
                float slot = k - p;
                place(g, order[k], slot, backAlpha(slot), 0, x, y, w, h);
            }
            if (p < 0.5f) place(g, order[0], 0, 1 - p * 2, p * 2 * w * 0.6f, x, y, w, h);
        }

        /** Texte aligné au début de la ligne (à droite en arabe). */
        private void text(Graphics2D g, String s, int x, int y, int w) {
            g.drawString(s, Settings.x(x, g.getFontMetrics().stringWidth(s), w), y);
        }
    }
}
