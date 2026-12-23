package com.ebanking.common;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Mise en forme partagée (montants, dates, numéros de compte). */
public final class Format {
    private Format() {}

    private static final DecimalFormatSymbols SYM = new DecimalFormatSymbols(Locale.FRANCE);
    static {
        SYM.setGroupingSeparator(' '); // espace fine insécable
        SYM.setDecimalSeparator(',');
    }

    public static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    public static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    /** Date en toutes lettres, dans la langue de l'interface. */
    public static DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRENCH);

    /** Appelé au changement de langue. */
    static void relocalize() {
        DAY = DateTimeFormatter.ofPattern("d MMM yyyy", I18n.locale());
        // la police arabe ne contient pas l'espace fine : espace insécable ordinaire en arabe
        SYM.setGroupingSeparator(I18n.rtl() ? '\u00A0' : '\u202F');
    }

    /** Formateur de date dans la langue de l'interface (mois et jours en toutes lettres). */
    public static DateTimeFormatter pattern(String p) { return DateTimeFormatter.ofPattern(p, I18n.locale()); }

    public static String number(double v) {
        return new DecimalFormat("#,##0.00", SYM).format(v);
    }

    public static String number4(double v) {
        return new DecimalFormat("#,##0.0000", SYM).format(v);
    }

    public static String money(double v) { return number(v) + " DA"; }

    public static String money(double v, Currency c) {
        return c == Currency.DZD ? money(v) : number(v) + " " + c.symbol;
    }

    public static String signedMoney(double v) { return (v >= 0 ? "+" : "−") + money(Math.abs(v)); }

    public static String signedMoney(double v, Currency c) { return (v >= 0 ? "+" : "−") + money(Math.abs(v), c); }

    /** Pourcentage à la française : 0.065 → "6,5 %". */
    public static String percent(double ratio) {
        return String.format(Locale.FRANCE, "%.1f %%", ratio * 100).replace(" %", " %");
    }

    /** "00211234567890" → "0021 1234 5678 90" */
    public static String account(String n) {
        if (n == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            if (i > 0 && i % 4 == 0) b.append(' ');
            b.append(n.charAt(i));
        }
        return b.toString();
    }

    /** Ne garde que les chiffres (l'utilisateur peut taper le numéro avec des espaces). */
    public static String digits(String s) { return s == null ? "" : s.replaceAll("\\D", ""); }

    /** Analyse un montant saisi ("12 500,50" ou "12500.5"). Renvoie NaN si invalide. */
    public static double parseAmount(String s) {
        if (s == null) return Double.NaN;
        String t = s.replaceAll("[\\s  ]", "").replace(',', '.');
        if (t.isEmpty() || !t.matches("\\d+(\\.\\d{0,2})?")) return Double.NaN;
        try { return Double.parseDouble(t); } catch (NumberFormatException e) { return Double.NaN; }
    }
}
