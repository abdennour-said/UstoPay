package com.ebanking.common;

import java.awt.Color;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Relevé de compte imprimable au format PDF (en-tête de la banque, synthèse, tableau des opérations). */
public final class StatementPdf {
    private StatementPdf() {}

    private static final Color BLUE = new Color(0x007AFF), INK = new Color(0x1C1C1E), GREY = new Color(0x6C6C70),
            LIGHT = new Color(0xF2F2F7), RULE = new Color(0xD1D1D6), GREEN = new Color(0x248A3D), RED = new Color(0xD70015);

    /**
     * Texte du relevé : en anglais si l'interface est en anglais, sinon en français
     * (les polices standard des PDF ne contiennent pas l'alphabet arabe).
     */
    private static String P(String fr) {
        if (I18n.lang() != I18n.Lang.EN || fr == null) return fr;
        if (fr.equals("Crédit")) return "Credit"; // colonne comptable (et non « prêt »)
        return I18n.tr(fr);
    }

    private static String P(String template, Object... args) {
        if (I18n.lang() != I18n.Lang.EN) {
            String t = template;
            for (int i = 0; i < args.length; i++) t = t.replace("{" + i + "}", String.valueOf(args[i]));
            return t;
        }
        return I18n.f(template, args);
    }

    private static final float M = 40, TOP_ROWS_START = 318, ROW_H = 17, PAGE_BOTTOM = 790;

    /**
     * @param txs   opérations du compte (dans n'importe quel ordre), toutes devises confondues
     * @param from  premier jour de la période (null = depuis l'ouverture)
     * @param to    dernier jour de la période (null = aujourd'hui)
     */
    public static byte[] build(AccountInfo a, List<Transaction> txs, Currency cur, LocalDate from, LocalDate to, String periodLabel) {
        LocalDate end = to == null ? LocalDate.now() : to;
        List<Transaction> rows = new ArrayList<>();
        double closing = 0;
        LocalDateTime lastBefore = null;
        for (Transaction t : txs) {
            if (t.cur() != cur) continue;
            LocalDate d = t.date.toLocalDate();
            if (d.isAfter(end)) continue;
            if (lastBefore == null || t.date.isAfter(lastBefore) || (t.date.equals(lastBefore))) {
                lastBefore = t.date;
                closing = t.balanceAfter;
            }
            if (from == null || !d.isBefore(from)) rows.add(t);
        }
        rows.sort((x, y) -> x.date.equals(y.date) ? Long.compare(x.id, y.id) : x.date.compareTo(y.date));
        if (!rows.isEmpty()) closing = rows.get(rows.size() - 1).balanceAfter;
        double credits = 0, debits = 0;
        for (Transaction t : rows) { if (t.amount > 0) credits += t.amount; else debits -= t.amount; }
        double opening = Math.round((closing - credits + debits) * 100) / 100.0;

        // 1er passage pour compter les pages, 2e passage avec « Page x / N » exact.
        PdfWriter draft = render(a, rows, cur, from, end, periodLabel, opening, credits, debits, closing, 0);
        return render(a, rows, cur, from, end, periodLabel, opening, credits, debits, closing, draft.pageCount())
                .toBytes(P("Relevé {0} – {1}", a.accountNumber, P(periodLabel)));
    }

    private static PdfWriter render(AccountInfo a, List<Transaction> rows, Currency cur, LocalDate from, LocalDate end,
                                    String periodLabel, double opening, double credits, double debits, double closing, int pages) {
        PdfWriter pdf = new PdfWriter();
        header(pdf, a, 1, pages);

        // ---- titulaire et compte
        float y = 104;
        pdf.rect(M, y, PdfWriter.WIDTH - 2 * M, 92, LIGHT);
        pdf.text(M + 14, y + 22, P("Titulaire"), false, 8, GREY);
        pdf.text(M + 14, y + 38, a.fullName(), true, 12, INK);
        pdf.text(M + 14, y + 54, PdfWriter.fit(a.address == null || a.address.isEmpty() ? "—" : a.address, false, 9, 230), false, 9, GREY);
        pdf.text(M + 14, y + 68, a.email + " · " + a.phone, false, 9, GREY);
        float cx = 310;
        pdf.text(cx, y + 22, P("Compte"), false, 8, GREY);
        pdf.text(cx, y + 38, Format.account(a.accountNumber), true, 12, INK);
        pdf.text(cx, y + 54, P(cur == Currency.DZD ? "Compte courant" : "Compte en devise") + " · " + P(cur.label) + " (" + cur + ")", false, 9, GREY);
        pdf.text(cx, y + 68, P("Période : {0}", P(periodLabel)), false, 9, GREY);

        // ---- synthèse
        y = 214;
        String[] k = {P("Solde initial"), P("Total crédits"), P("Total débits"), P("Solde final")};
        double[] v = {opening, credits, debits, closing};
        Color[] c = {INK, GREEN, INK, BLUE};
        float colW = (PdfWriter.WIDTH - 2 * M) / 4;
        for (int i = 0; i < 4; i++) {
            float x = M + i * colW;
            pdf.text(x, y + 12, k[i], false, 8, GREY);
            pdf.text(x, y + 32, (i == 2 && v[i] > 0 ? "- " : "") + Format.money(v[i], cur), true, 14, c[i]);
        }
        pdf.text(M, y + 60, from == null ? P("{0} opération(s) depuis l'ouverture du compte", rows.size())
                : P("{0} opération(s) du {1} au {2}", rows.size(), from.format(Format.DATE), end.format(Format.DATE)), false, 9, GREY);

        // ---- tableau
        y = TOP_ROWS_START - 26;
        tableHead(pdf, y);
        y += 20;
        int page = 1;
        int index = 0;
        for (Transaction t : rows) {
            if (y + ROW_H > PAGE_BOTTOM) {
                footer(pdf, page, pages);
                pdf.newPage();
                page++;
                header(pdf, a, page, pages);
                y = 104;
                tableHead(pdf, y);
                y += 20;
            }
            if (index++ % 2 == 1) pdf.rect(M, y - 12, PdfWriter.WIDTH - 2 * M, ROW_H, new Color(0xF7F7FA));
            pdf.text(COLS[0], y, t.date.format(Format.DATE_TIME), false, 8.5f, INK);
            String label = P(t.label) + (t.counterpartyName != null ? " · " + t.counterpartyName : "");
            pdf.text(COLS[1], y, PdfWriter.fit(P(t.type.label), true, 8.5f, 98), true, 8.5f, INK);
            pdf.text(COLS[2], y, PdfWriter.fit(label, false, 8.5f, COLS[3] - COLS[2] - 70), false, 8.5f, GREY);
            if (t.amount < 0) pdf.textRight(COLS[3], y, Format.number(-t.amount), false, 8.5f, INK);
            if (t.amount > 0) pdf.textRight(COLS[4], y, Format.number(t.amount), false, 8.5f, GREEN);
            pdf.textRight(COLS[5], y, Format.number(t.balanceAfter), true, 8.5f, INK);
            y += ROW_H;
        }
        if (rows.isEmpty()) pdf.text(M + 8, y + 4, P("Aucune opération sur la période."), false, 10, GREY);
        else {
            pdf.line(M, y - 9, PdfWriter.WIDTH - M, y - 9, 0.6f, RULE);
            pdf.text(COLS[2], y + 6, P("Totaux de la période"), true, 9, INK);
            pdf.textRight(COLS[3], y + 6, Format.number(debits), true, 9, INK);
            pdf.textRight(COLS[4], y + 6, Format.number(credits), true, 9, GREEN);
            pdf.textRight(COLS[5], y + 6, Format.number(closing), true, 9, BLUE);
        }
        footer(pdf, page, pages);
        return pdf;
    }

    /** Abscisses : date, type, libellé, débit (bord droit), crédit (bord droit), solde (bord droit). */
    private static final float[] COLS = {M + 6, M + 80, M + 184, 420, 488, PdfWriter.WIDTH - M - 6};

    private static void tableHead(PdfWriter pdf, float y) {
        pdf.rect(M, y - 13, PdfWriter.WIDTH - 2 * M, 20, BLUE);
        Color w = Color.WHITE;
        pdf.text(COLS[0], y, P("Date"), true, 8.5f, w);
        pdf.text(COLS[1], y, P("Opération"), true, 8.5f, w);
        pdf.text(COLS[2], y, P("Libellé"), true, 8.5f, w);
        pdf.textRight(COLS[3], y, P("Débit"), true, 8.5f, w);
        pdf.textRight(COLS[4], y, P("Crédit"), true, 8.5f, w);
        pdf.textRight(COLS[5], y, P("Solde"), true, 8.5f, w);
    }

    private static void header(PdfWriter pdf, AccountInfo a, int page, int pages) {
        pdf.rect(0, 0, PdfWriter.WIDTH, 6, BLUE);
        pdf.text(M, 46, "UstoPay", true, 22, BLUE);
        pdf.text(M, 64, P("Banque en ligne · Relevé de compte"), false, 10, GREY);
        pdf.textRight(PdfWriter.WIDTH - M, 46, P("RELEVÉ DE COMPTE"), true, 12, INK);
        pdf.textRight(PdfWriter.WIDTH - M, 64, P("Édité le {0}", LocalDate.now().format(Format.DATE))
                + (page > 1 ? " · " + a.fullName() + " · " + Format.account(a.accountNumber) : ""), false, 9, GREY);
        pdf.line(M, 80, PdfWriter.WIDTH - M, 80, 0.6f, RULE);
    }

    private static void footer(PdfWriter pdf, int page, int pages) {
        pdf.line(M, 808, PdfWriter.WIDTH - M, 808, 0.6f, RULE);
        pdf.text(M, 822, P("Document généré par l'application UstoPay (Java RMI). Montants en devise du compte."), false, 7.5f, GREY);
        pdf.textRight(PdfWriter.WIDTH - M, 822, P("Page {0} / {1}", page, Math.max(pages, page)), false, 7.5f, GREY);
    }
}
