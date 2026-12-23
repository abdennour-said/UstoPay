package com.ebanking.common;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Traduction de l'interface : français (langue source), anglais et arabe (de droite à gauche).
 *
 * Le dictionnaire {@code i18n.tsv} associe chaque texte français à sa traduction. Une entrée peut contenir
 * des paramètres {0}, {1}… : elle sert alors de modèle et reconnaît aussi les textes construits par
 * concaténation (« Solde 1 200,00 DA » ↔ « Solde {0} »), y compris ceux envoyés par le serveur.
 * Les valeurs reconnues sont elles-mêmes traduites (« Échec : Solde insuffisant. »).
 *
 * Les composants graphiques passent leur texte par {@link #tr(String)} : le code des pages reste en français.
 */
public final class I18n {
    private I18n() {}

    public enum Lang {
        FR("fr", "Français", false), EN("en", "English", false), AR("ar", "العربية", true);
        public final String code, nativeName;
        public final boolean rtl;
        Lang(String code, String nativeName, boolean rtl) { this.code = code; this.nativeName = nativeName; this.rtl = rtl; }
        public Locale locale() { return this == AR ? new Locale("ar", "DZ") : this == EN ? Locale.UK : Locale.FRANCE; }
        public static Lang of(String code) {
            for (Lang l : values()) if (l.code.equalsIgnoreCase(code)) return l;
            return FR;
        }
    }

    private static volatile Lang lang = Lang.FR;
    private static final Map<String, String[]> EXACT = new HashMap<>();
    private static final List<Template> TEMPLATES = new ArrayList<>();
    private static final Map<String, String> CACHE = Collections.synchronizedMap(new LinkedHashMap<String, String>(512, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 4000; }
    });
    /** Textes sans traduction rencontrés (mode -Di18n.debug=true), pour compléter le dictionnaire. */
    private static final Set<String> MISSING = Collections.synchronizedSet(new TreeSet<>());
    private static final boolean DEBUG = Boolean.getBoolean("i18n.debug");

    private static final class Template {
        final Pattern pattern;
        final String[] values; // en, ar
        final int literal;     // longueur du texte fixe : les modèles les plus précis passent d'abord
        Template(Pattern p, String[] v, int literal) { pattern = p; values = v; this.literal = literal; }
    }

    static { load(); }

    private static void load() {
        try (InputStream in = I18n.class.getResourceAsStream("i18n.tsv")) {
            if (in == null) return;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] c = line.split("\t", -1);
                if (c.length < 3) continue;
                String fr = unescape(c[0]);
                String[] v = {unescape(c[1]), unescape(c[2])};
                EXACT.put(fr, v);
                if (fr.contains("{0}")) TEMPLATES.add(compile(fr, v));
            }
            TEMPLATES.sort((a, b) -> b.literal - a.literal);
        } catch (Exception e) {
            System.err.println("i18n : dictionnaire illisible (" + e + ")");
        }
    }

    private static String unescape(String s) { return s.replace("\\n", "\n").replace("\\t", "\t"); }

    private static Template compile(String fr, String[] v) {
        StringBuilder re = new StringBuilder("^");
        Matcher m = Pattern.compile("\\{(\\d)\\}").matcher(fr);
        int last = 0, literal = 0;
        List<Integer> order = new ArrayList<>();
        while (m.find()) {
            String lit = fr.substring(last, m.start());
            re.append(Pattern.quote(lit));
            literal += lit.length();
            re.append("(?<p").append(m.group(1)).append(">.*?)");
            order.add(Integer.parseInt(m.group(1)));
            last = m.end();
        }
        String tail = fr.substring(last);
        re.append(Pattern.quote(tail)).append("$");
        literal += tail.length();
        return new Template(Pattern.compile(re.toString(), Pattern.DOTALL), v, literal);
    }

    // ------------------------------------------------------------------ API

    public static Lang lang() { return lang; }

    public static void set(Lang l) {
        lang = l == null ? Lang.FR : l;
        CACHE.clear();
        Format.relocalize();
    }

    public static boolean rtl() { return lang.rtl; }

    public static Locale locale() { return lang.locale(); }

    /** Traduit un texte français (exact ou par modèle). Texte inconnu : renvoyé tel quel. */
    public static String tr(String s) {
        if (s == null || lang == Lang.FR || s.isEmpty()) return s;
        String hit = CACHE.get(s);
        if (hit != null) return hit;
        String out = translate(s, 0);
        if (lang.rtl) out = keepNumbersLtr(out);
        CACHE.put(s, out);
        return out;
    }

    private static final java.util.regex.Pattern DIGIT_SPACE = java.util.regex.Pattern.compile("(\\d)([ \u00A0\u202F])(?=\\d)");

    /**
     * Dans une phrase arabe, les nombres écrits par groupes (« 3911 1936 2775 65 », « 1 030 811,88 »)
     * seraient affichés groupes inversés : une marque gauche-à-droite (invisible) les garde dans l'ordre.
     */
    static String keepNumbersLtr(String s) {
        if (s.indexOf(' ') < 0 && s.indexOf('\u00A0') < 0 && s.indexOf('\u202F') < 0) return s;
        return DIGIT_SPACE.matcher(s).replaceAll("$1\u200E$2");
    }

    /** Modèle avec paramètres : f("Bonjour, {0}", nom). */
    public static String f(String template, Object... args) {
        String t = lang == Lang.FR ? template : exact(template);
        if (t == null) t = template;
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            t = t.replace("{" + i + "}", a instanceof String ? tr((String) a) : String.valueOf(a));
        }
        return t;
    }

    private static String exact(String s) {
        String[] v = EXACT.get(s);
        if (v == null) return null;
        String t = v[lang == Lang.EN ? 0 : 1];
        return t.isEmpty() ? null : t;
    }

    private static String translate(String s, int depth) {
        String e = exact(s);
        if (e != null) return e;
        // espaces de début / fin conservés autour de la traduction
        String trimmed = s.trim();
        if (!trimmed.equals(s) && !trimmed.isEmpty()) {
            String t = translate(trimmed, depth);
            if (!t.equals(trimmed)) return s.substring(0, s.indexOf(trimmed)) + t + s.substring(s.indexOf(trimmed) + trimmed.length());
            return s;
        }
        if (depth < 3) {
            for (Template t : TEMPLATES) {
                Matcher m = t.pattern.matcher(s);
                if (!m.matches()) continue;
                String out = t.values[lang == Lang.EN ? 0 : 1];
                if (out.isEmpty()) continue;
                for (int i = 0; i <= 5; i++) {
                    String g;
                    try { g = m.group("p" + i); } catch (IllegalArgumentException ex) { continue; }
                    out = out.replace("{" + i + "}", translate(g, depth + 1));
                }
                return out;
            }
        }
        if (DEBUG && depth == 0 && s.matches("(?s).*[A-Za-zÀ-ÿ]{3,}.*")) {
            if (MISSING.add(s)) System.err.println("[i18n] " + s.replace("\n", "\\n"));
        }
        return s;
    }

    public static Set<String> missing() { return MISSING; }
}
