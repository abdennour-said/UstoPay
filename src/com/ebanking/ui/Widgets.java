package com.ebanking.ui;

import com.ebanking.common.CreditRequest;
import com.ebanking.common.Format;
import com.ebanking.common.I18n;
import com.ebanking.common.Installment;
import com.ebanking.common.Message;
import com.ebanking.common.Transaction;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

/** Composants métier réutilisés par l'application client et l'espace banquier. */
public final class Widgets {
    private Widgets() {}

    // ------------------------------------------------------------------ ligne de relevé

    public static class TxRow extends JComponent {
        private final Transaction t;
        private final Spring hover = Spring.ui(0, this::repaint);

        public TxRow(Transaction t) {
            this.t = t;
            setPreferredSize(new Dimension(300, 62));
            setToolTipText(t.counterparty != null
                    ? I18n.f(t.isCredit() ? "De {0}" : "Vers {0}", t.counterpartyName + " · " + Format.account(t.counterparty))
                    : I18n.tr(t.label));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover.setTarget(1); }
                @Override public void mouseExited(MouseEvent e) { hover.setTarget(0); }
            });
        }

        static Icons iconFor(Transaction.Type type) {
            switch (type) {
                case DEPOSIT: return Icons.PLUS;
                case WITHDRAWAL: return Icons.MINUS;
                case TRANSFER_IN: return Icons.IN;
                case TRANSFER_OUT: return Icons.OUT;
                case CREDIT: return Icons.CREDIT;
                case EXCHANGE: return Icons.CURRENCY;
                case INSTALLMENT: case EARLY_REPAYMENT: return Icons.PERCENT;
                case COUNTER_DEPOSIT: return Icons.PLUS;
                case COUNTER_WITHDRAWAL: return Icons.MINUS;
                default: return Icons.BANK;
            }
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int w = getWidth(), h = getHeight();
            if (hover.value > 0.01) {
                g.setColor(Theme.alpha(Theme.OVERLAY, (Theme.dark ? 0.05 : 0.03) * hover.value));
                g.fillRoundRect(-8, 2, w + 16, h - 4, 16, 16);
            }
            Color tint = t.type == Transaction.Type.OPENING ? Theme.TERTIARY
                    : t.isCredit() ? Theme.GREEN_TEXT : Theme.ACCENT;
            g.setColor(Theme.alpha(tint, 0.12));
            int d = 38, cy = (h - d) / 2;
            g.fillOval(Settings.x(0, d, w), cy, d, d);
            iconFor(t.type).paint(g, Settings.x(10, 18, w), cy + 10, 18, tint);

            String title = I18n.tr(t.label);
            String sub = I18n.tr(t.type.label) + (t.counterpartyName != null ? " · " + t.counterpartyName : "")
                    + " · " + t.date.format(Format.DATE_TIME);
            String amount = t.type == Transaction.Type.OPENING ? "—" : Format.signedMoney(t.amount, t.cur());
            String after = I18n.f("Solde {0}", (t.cur() == com.ebanking.common.Currency.DZD ? "" : t.cur() + " ")
                    + Format.money(t.balanceAfter, t.cur()));

            g.setFont(Theme.font(15, Theme.SEMIBOLD));
            FontMetrics fa = g.getFontMetrics();
            int aw = fa.stringWidth(amount);
            g.setColor(t.isCredit() && t.amount > 0 ? Theme.GREEN_TEXT : Theme.LABEL);
            g.drawString(amount, Settings.x(w - aw, aw, w), h / 2 - 3);
            g.setFont(Theme.font(12, Theme.REGULAR));
            FontMetrics fs = g.getFontMetrics();
            g.setColor(Theme.TERTIARY);
            g.drawString(after, Settings.x(w - fs.stringWidth(after), fs.stringWidth(after), w), h / 2 + 15);

            int textMax = w - 52 - Math.max(aw, fs.stringWidth(after)) - 16;
            g.setFont(Theme.font(15, Theme.MEDIUM));
            g.setColor(Theme.LABEL);
            String t1 = ellipsize(title, g.getFontMetrics(), textMax);
            g.drawString(t1, Settings.x(52, g.getFontMetrics().stringWidth(t1), w), h / 2 - 3);
            g.setFont(Theme.font(12, Theme.REGULAR));
            g.setColor(Theme.SECONDARY);
            String t2 = ellipsize(sub, g.getFontMetrics(), textMax);
            g.drawString(t2, Settings.x(52, g.getFontMetrics().stringWidth(t2), w), h / 2 + 15);
            g.dispose();
        }
    }

    public static String ellipsize(String s, FontMetrics fm, int max) {
        if (s == null) return "";
        if (fm.stringWidth(s) <= max) return s;
        while (s.length() > 1 && fm.stringWidth(s + "…") > max) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    public static JComponent txList(List<Transaction> txs) {
        if (txs.isEmpty()) return UI.empty(Icons.LIST, "Aucune opération pour le moment");
        java.util.List<JComponent> rows = new java.util.ArrayList<>();
        for (Transaction t : txs) rows.add(new TxRow(t));
        return UI.separated(rows);
    }

    // ------------------------------------------------------------------ carte de solde

    /** Carte bancaire en dégradé ; le solde s'anime (ressort amorti) quand il change. */
    public static class BalanceCard extends JComponent {
        private final Spring amount = new Spring(0, 0.6, 1.0, this::repaint);
        private String holder = "", number = "";
        private boolean first = true;

        public BalanceCard() { setPreferredSize(new Dimension(380, 230)); }

        public void set(double balance, String holder, String number) {
            this.holder = holder;
            this.number = number;
            if (first) { amount.snap(balance); first = false; } else amount.setTarget(balance);
            repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int m = 14; // marge : l'ombre reste entièrement visible
            int w = getWidth() - 2 * m, h = getHeight() - 2 * m - 4;
            Theme.shadow(g, m, m, w, h, 26, 10, 0.22);
            g.translate(m, m);
            g.setPaint(new GradientPaint(0, 0, Theme.GRADIENT_A, w, h, Theme.GRADIENT_B));
            g.fillRoundRect(0, 0, w, h, 26, 26);
            // reflets
            g.setClip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, 26, 26));
            g.setColor(new Color(255, 255, 255, 26));
            g.fillOval(w - 220, -120, 340, 300);
            g.setColor(new Color(255, 255, 255, 16));
            g.fillOval(-80, h - 90, 260, 200);
            g.setClip(null);
            g.setColor(new Color(255, 255, 255, 60));
            g.drawRoundRect(0, 0, w - 1, h - 1, 26, 26);

            g.setColor(new Color(255, 255, 255, 215));
            g.setFont(Theme.font(13, Theme.SEMIBOLD));
            g.drawString(I18n.tr("Solde disponible"), 24, 36);
            Icons.BANK.paint(g, w - 46, 20, 22, new Color(255, 255, 255, 220));

            g.setColor(Color.WHITE);
            g.setFont(Theme.font(38, Theme.BOLD));
            String v = Format.number(amount.value);
            g.drawString(v, 24, 92);
            int vw = g.getFontMetrics().stringWidth(v);
            g.setFont(Theme.font(20, Theme.SEMIBOLD));
            g.drawString(" DA", 24 + vw, 92);

            g.setFont(Theme.font(16, Theme.MEDIUM));
            g.setColor(new Color(255, 255, 255, 235));
            g.drawString(Format.account(number), 24, h - 46);
            g.setFont(Theme.font(12, Theme.SEMIBOLD));
            g.setColor(new Color(255, 255, 255, 190));
            g.drawString(holder.toUpperCase(), 24, h - 22);
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ messagerie

    /** Bulle de message, alignée à droite pour "moi", à gauche pour l'interlocuteur. */
    static class Bubble extends JComponent {
        final Message m;
        final boolean mine;
        final UI.TextBlock measure;

        Bubble(Message m, boolean mine) {
            this.m = m;
            this.mine = mine;
            measure = new UI.TextBlock(m.text, 14, Theme.REGULAR, Theme.LABEL);
        }

        private int maxText() { return Math.max(120, (int) ((getWidth() > 0 ? getWidth() : 600) * 0.66) - 28); }

        @Override public Dimension getPreferredSize() {
            int lines = measure.lines(maxText()).size();
            return new Dimension(200, lines * 20 + 22 + 18);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            g.setFont(Theme.font(14, Theme.REGULAR));
            FontMetrics fm = g.getFontMetrics();
            List<String> lines = measure.lines(maxText());
            int tw = 0;
            for (String l : lines) tw = Math.max(tw, fm.stringWidth(l));
            int bw = tw + 28, bh = lines.size() * 20 + 18;
            boolean right = mine != I18n.rtl(); // en arabe, mes messages passent à gauche
            int x = right ? getWidth() - bw : 0;
            g.setColor(mine ? Theme.ACCENT : Theme.BUBBLE);
            g.fillRoundRect(x, 0, bw, bh, 34, 34);
            g.setColor(mine ? Color.WHITE : Theme.LABEL);
            int y = 9 + (20 - fm.getHeight()) / 2 + fm.getAscent();
            for (String l : lines) { g.drawString(l, x + 14, y); y += 20; }
            g.setFont(Theme.font(11, Theme.REGULAR));
            g.setColor(Theme.TERTIARY);
            String time = m.date.toLocalDate().equals(LocalDate.now()) ? m.date.format(Format.TIME) : m.date.format(Format.DATE_TIME);
            if (mine && m.read) time += " · " + I18n.tr("Lu");
            FontMetrics f2 = g.getFontMetrics();
            g.drawString(time, right ? getWidth() - f2.stringWidth(time) - 6 : 6, bh + 14);
            g.dispose();
        }
    }

    /** Conversation complète : fil de bulles + zone de saisie. */
    public static class ChatView extends JPanel {
        private final UI.Page thread = new UI.Page(6);
        private final JScrollPane scroll;
        private final Field input = new Field(null, "Écrire un message…");
        private final Button send = new Button(null, Icons.SEND, Button.Style.PRIMARY, true);
        private final boolean meIsBanker;
        private String signature = "";

        public ChatView(boolean meIsBanker, Consumer<String> onSend) {
            super(new BorderLayout());
            this.meIsBanker = meIsBanker;
            setOpaque(false);
            thread.setBorder(new EmptyBorder(16, 4, 12, 4));
            scroll = UI.scroll(thread);
            add(scroll, BorderLayout.CENTER);

            send.setPreferredSize(new Dimension(44, 44));
            JPanel composer = Stack.h(10, Stack.flex(input), send);
            composer.setBorder(new EmptyBorder(10, 0, 0, 0));
            add(composer, BorderLayout.SOUTH);

            Runnable doSend = () -> {
                String t = input.text();
                if (t.isEmpty()) return;
                input.setText("");
                onSend.accept(t);
            };
            send.onClick(doSend);
            input.onEnter(doSend);
        }

        public void focusInput() { input.focus(); }

        /** Remplace le fil (ne reconstruit que s'il a changé) et défile jusqu'au dernier message. */
        public void setMessages(List<Message> messages) {
            StringBuilder sig = new StringBuilder();
            for (Message m : messages) sig.append(m.id).append(m.read ? 'r' : 'u').append(',');
            if (sig.toString().equals(signature)) return;
            signature = sig.toString();
            thread.removeAll();
            if (messages.isEmpty()) thread.add(UI.empty(Icons.CHAT, "Aucun message. Écrivez le premier !"));
            LocalDate day = null;
            for (Message m : messages) {
                LocalDate d = m.date.toLocalDate();
                if (!d.equals(day)) {
                    day = d;
                    JLabel l = UI.label(d.equals(LocalDate.now()) ? "Aujourd'hui" : d.format(Format.DAY), 12, Theme.SEMIBOLD, Theme.TERTIARY);
                    l.setHorizontalAlignment(SwingConstants.CENTER);
                    l.setBorder(new EmptyBorder(8, 0, 4, 0));
                    thread.add(l);
                }
                thread.add(new Bubble(m, m.fromBanker == meIsBanker));
            }
            thread.revalidate();
            thread.repaint();
            SwingUtilities.invokeLater(() -> {
                thread.validate();
                JScrollBar bar = scroll.getVerticalScrollBar();
                bar.setValue(bar.getMaximum());
            });
        }

        public void reset() { signature = ""; }
    }

    // ------------------------------------------------------------------ jauge

    /** Jauge animée (part du salaire consommée par les mensualités, etc.). */
    public static class Meter extends JComponent {
        private final Spring a = Spring.ui(0, this::repaint), b = Spring.ui(0, this::repaint);
        private double limit = 0.3, scale = 0.5;
        private Color color = Theme.ACCENT;

        private boolean progressMode;

        public Meter() { setPreferredSize(new Dimension(200, 34)); }

        /** Mode « barre de progression » (0..1), sans repère de plafond. */
        public void setProgress(double done) {
            progressMode = true;
            color = Theme.GREEN;
            a.setTarget(0);
            b.setTarget(Math.max(0, Math.min(1, done)));
            setPreferredSize(new Dimension(200, 16));
            revalidate();
        }

        /** @param existing part déjà utilisée, @param added part ajoutée (fractions du total) */
        public void set(double existing, double added, double limit, double scale) {
            this.limit = limit;
            this.scale = scale;
            a.setTarget(Math.min(existing / scale, 1));
            b.setTarget(Math.min((existing + added) / scale, 1));
            color = existing + added > limit + 1e-9 ? Theme.RED : Theme.GREEN;
            repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.hq(g0);
            int w = getWidth(), h = progressMode ? 6 : 10, y = 4;
            g.setColor(Theme.FILL_STRONG);
            g.fillRoundRect(0, y, w, h, h, h);
            g.setColor(color);
            g.fillRoundRect(0, y, (int) Math.round(w * b.value), h, h, h);
            g.setColor(Theme.mix(color, Color.BLACK, 0.25));
            if (a.value > 0.001) g.fillRoundRect(0, y, (int) Math.round(w * a.value), h, h, h);
            if (progressMode) { g.dispose(); return; }
            int lx = (int) Math.round(w * limit / scale);
            g.setColor(Theme.LABEL);
            g.fillRect(lx - 1, y - 3, 2, h + 6);
            g.setFont(Theme.font(11, Theme.SEMIBOLD));
            String s = I18n.f("Plafond {0} %", Math.round(limit * 100));
            FontMetrics fm = g.getFontMetrics();
            g.setColor(Theme.SECONDARY);
            g.drawString(s, Math.min(w - fm.stringWidth(s), Math.max(0, lx - fm.stringWidth(s) / 2)), y + h + 16);
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ échéancier

    private static final String[] SCHEDULE_COLS = {"N°", "Échéance", "Mensualité", "Remboursé", "Restant dû", "État"};
    private static final double[] SCHEDULE_W = {0.08, 0.18, 0.18, 0.18, 0.20, 0.18};

    /** Tableau d'amortissement d'un crédit, dans une feuille modale. */
    public static void showSchedule(Component owner, CreditRequest c, List<Installment> rows) {
        JPanel content = Stack.v(12);
        content.add(Stack.h(14, new UI.IconBadge(Icons.CALENDAR, Theme.ACCENT, 44),
                Stack.flex(Stack.v(2, UI.label("Échéancier du crédit n°" + c.id, 19, Theme.BOLD, Theme.LABEL),
                        UI.caption(Format.money(c.amount) + " sur " + c.months + " mois, sans intérêts"
                                + " · accordé le " + c.date.format(Format.DATE))))));
        double paid = 0;
        int paidCount = 0, late = 0;
        for (Installment i : rows) {
            if (i.status == Installment.Status.PAID) { paid += i.payment; paidCount++; }
            if (i.status == Installment.Status.LATE) late++;
        }
        content.add(Stack.cols(4, 10,
                fact("Échéances payées", paidCount + " / " + rows.size()),
                fact("Déjà remboursé", Format.money(paid)),
                fact("Capital restant", Format.money(c.closed ? 0 : c.remainingPrincipal)),
                fact("Total à rembourser", Format.money(c.amount))));
        if (late > 0)
            content.add(UI.label(late + " échéance(s) en retard : solde insuffisant au moment du prélèvement.", 13, Theme.MEDIUM, Theme.RED_TEXT));

        JPanel table = Stack.v(0);
        table.add(scheduleRow(SCHEDULE_COLS, true, null));
        for (Installment i : rows) {
            Color st = i.status == Installment.Status.PAID ? Theme.GREEN_TEXT : i.status == Installment.Status.LATE ? Theme.RED_TEXT
                    : i.status == Installment.Status.CANCELLED ? Theme.TERTIARY : Theme.SECONDARY;
            table.add(scheduleRow(new String[] {String.valueOf(i.number), i.dueDate.format(Format.DATE), Format.number(i.payment),
                    Format.number(c.amount - i.remaining), Format.number(i.remaining), i.status.label}, false, st));
        }
        JScrollPane sp = UI.scroll(table);
        sp.setPreferredSize(new Dimension(660, Math.min(360, 34 * (rows.size() + 1) + 4)));
        content.add(sp);
        Button close = new Button("Fermer", Button.Style.SECONDARY);
        content.add(close);
        Sheet sheet = Sheet.open(owner, content, 720);
        close.onClick(sheet::close);
    }

    private static JComponent fact(String k, String v) {
        JPanel p = Stack.v(2, UI.caption(k), UI.label(v, 15, Theme.BOLD, Theme.LABEL));
        p.setBorder(new EmptyBorder(8, 10, 8, 10));
        return p;
    }

    private static JComponent scheduleRow(String[] cells, boolean head, Color statusColor) {
        JComponent row = new JComponent() {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.hq(g0);
                int w = getWidth(), h = getHeight();
                if (head) { g.setColor(Theme.FILL); g.fillRoundRect(0, 0, w, h, 12, 12); }
                else { g.setColor(Theme.SEPARATOR); g.fillRect(0, h - 1, w, 1); }
                g.setFont(Theme.font(head ? 12 : 13, head ? Theme.SEMIBOLD : Theme.REGULAR));
                FontMetrics fm = g.getFontMetrics();
                double x = 8;
                for (int i = 0; i < cells.length; i++) {
                    int cw = (int) ((w - 16) * SCHEDULE_W[i]);
                    g.setColor(head ? Theme.SECONDARY : i == cells.length - 1 ? statusColor : Theme.LABEL);
                    String t = ellipsize(I18n.tr(cells[i]), fm, cw - 6);
                    boolean right = i >= 2 && i <= 5;
                    int tx = (int) (right ? x + cw - 10 - fm.stringWidth(t) : x);
                    tx = Settings.x(tx, fm.stringWidth(t), w); // colonnes en miroir en arabe
                    g.drawString(t, tx, (h - fm.getHeight()) / 2 + fm.getAscent());
                    x += cw;
                }
                g.dispose();
            }
        };
        row.setPreferredSize(new Dimension(600, head ? 30 : 34));
        return row;
    }
}
