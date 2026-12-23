package com.ebanking.common;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.Deflater;

/**
 * Générateur PDF minimal, sans bibliothèque externe : pages A4, texte en Helvetica / Helvetica-Bold
 * (polices standard des lecteurs PDF, encodage WinAnsi pour les accents), rectangles et traits.
 *
 * Les coordonnées sont en points (1/72 de pouce), mesurées depuis le HAUT de la page.
 */
public final class PdfWriter {

    public static final float WIDTH = 595.28f, HEIGHT = 841.89f; // A4

    private final List<StringBuilder> pages = new ArrayList<>();
    private StringBuilder cur;
    private final CharsetEncoder ansi = Charset.forName("windows-1252").newEncoder();

    public PdfWriter() { newPage(); }

    public void newPage() {
        cur = new StringBuilder();
        pages.add(cur);
    }

    public int pageCount() { return pages.size(); }

    // ------------------------------------------------------------------ dessin

    public void text(float x, float y, String s, boolean bold, float size, Color c) {
        cur.append("BT /").append(bold ? "F2" : "F1").append(' ').append(n(size)).append(" Tf ")
                .append(color(c, false)).append(' ')
                .append(n(x)).append(' ').append(n(HEIGHT - y)).append(" Td (").append(escape(s)).append(") Tj ET\n");
    }

    /** Texte aligné à droite sur {@code right}. */
    public void textRight(float right, float y, String s, boolean bold, float size, Color c) {
        text(right - width(s, bold, size), y, s, bold, size, c);
    }

    public void rect(float x, float y, float w, float h, Color fill) {
        cur.append(color(fill, false)).append(' ').append(n(x)).append(' ').append(n(HEIGHT - y - h)).append(' ')
                .append(n(w)).append(' ').append(n(h)).append(" re f\n");
    }

    public void line(float x1, float y1, float x2, float y2, float width, Color c) {
        cur.append(color(c, true)).append(' ').append(n(width)).append(" w ")
                .append(n(x1)).append(' ').append(n(HEIGHT - y1)).append(" m ")
                .append(n(x2)).append(' ').append(n(HEIGHT - y2)).append(" l S\n");
    }

    /** Tronque le texte avec « … » pour qu'il tienne dans {@code max} points. */
    public static String fit(String s, boolean bold, float size, float max) {
        if (s == null) return "";
        if (width(s, bold, size) <= max) return s;
        while (s.length() > 1 && width(s + "…", bold, size) > max) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    // ------------------------------------------------------------------ métriques Helvetica (unités /1000)

    private static final short[] REG = {
            278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278, // 32-47
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556, // 48-63
            1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778, // 64-79
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556, // 80-95
            333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556, // 96-111
            556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584};     // 112-126
    private static final short[] BOLD = {
            278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,
            975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,
            333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611,
            611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584};

    public static float width(String s, boolean bold, float size) {
        short[] t = bold ? BOLD : REG;
        float w = 0;
        for (char ch : normalize(s).toCharArray()) {
            char base = ch;
            if (ch > 126) {
                String d = Normalizer.normalize(String.valueOf(ch), Normalizer.Form.NFD);
                base = d.isEmpty() ? ch : d.charAt(0);
            }
            if (base >= 32 && base <= 126) w += t[base - 32];
            else if (ch == '€') w += 556;
            else if (ch == '…') w += 1000;
            else if (ch == '«' || ch == '»') w += 556;
            else w += 556;
        }
        return w * size / 1000f;
    }

    /** Remplace les caractères absents de l'encodage WinAnsi. */
    private static String normalize(String s) {
        return s.replace(' ', ' ').replace(' ', ' ').replace(' ', ' ')
                .replace('−', '-').replace("→", "->").replace('–', '-');
    }

    private String escape(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : normalize(s).toCharArray()) {
            int code;
            if (ch < 128) code = ch;
            else {
                try {
                    byte[] e = ansi.encode(java.nio.CharBuffer.wrap(new char[] {ch})).array();
                    code = e.length > 0 ? e[0] & 0xFF : '?';
                } catch (Exception ex) {
                    code = '?';
                }
            }
            if (code == '(' || code == ')' || code == '\\') b.append('\\').append((char) code);
            else if (code < 32 || code > 126) b.append(String.format("\\%03o", code));
            else b.append((char) code);
        }
        return b.toString();
    }

    private static String color(Color c, boolean stroke) {
        return n(c.getRed() / 255f) + " " + n(c.getGreen() / 255f) + " " + n(c.getBlue() / 255f) + (stroke ? " RG" : " rg");
    }

    private static String n(float v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.equals("-0") ? "0" : s;
    }

    // ------------------------------------------------------------------ sérialisation

    public byte[] toBytes(String title) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>();
        int pageCount = pages.size();
        int firstPage = 5; // 1 catalogue, 2 pages, 3-4 polices, puis (page, contenu) par page
        int infoObj = firstPage + pageCount * 2;

        write(out, "%PDF-1.4\n%âãÏÓ\n");
        obj(out, offsets, "<< /Type /Catalog /Pages 2 0 R >>");
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pageCount; i++) kids.append(firstPage + i * 2).append(" 0 R ");
        obj(out, offsets, "<< /Type /Pages /Kids [" + kids + "] /Count " + pageCount + " >>");
        obj(out, offsets, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");
        obj(out, offsets, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>");
        for (int i = 0; i < pageCount; i++) {
            obj(out, offsets, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + n(WIDTH) + " " + n(HEIGHT) + "]"
                    + " /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents " + (firstPage + i * 2 + 1) + " 0 R >>");
            byte[] raw = pages.get(i).toString().getBytes(StandardCharsets.ISO_8859_1);
            byte[] z = deflate(raw);
            offsets.add(out.size());
            write(out, (offsets.size()) + " 0 obj\n<< /Length " + z.length + " /Filter /FlateDecode >>\nstream\n");
            out.write(z, 0, z.length);
            write(out, "\nendstream\nendobj\n");
        }
        obj(out, offsets, "<< /Title (" + escape(title) + ") /Producer (UstoPay) >>");

        int xref = out.size();
        StringBuilder x = new StringBuilder("xref\n0 " + (offsets.size() + 1) + "\n0000000000 65535 f \n");
        for (int off : offsets) x.append(String.format("%010d 00000 n \n", off));
        x.append("trailer\n<< /Size ").append(offsets.size() + 1).append(" /Root 1 0 R /Info ").append(infoObj)
                .append(" 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        write(out, x.toString());
        return out.toByteArray();
    }

    private static void obj(ByteArrayOutputStream out, List<Integer> offsets, String body) {
        offsets.add(out.size());
        write(out, offsets.size() + " 0 obj\n" + body + "\nendobj\n");
    }

    private static void write(ByteArrayOutputStream out, String s) {
        byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
        out.write(b, 0, b.length);
    }

    private static byte[] deflate(byte[] raw) {
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        d.setInput(raw);
        d.finish();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        while (!d.finished()) {
            int k = d.deflate(buf);
            o.write(buf, 0, k);
        }
        d.end();
        return o.toByteArray();
    }
}
