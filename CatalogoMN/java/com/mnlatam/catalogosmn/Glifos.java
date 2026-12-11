package com.mnlatam.catalogosmn;

import java.util.HashMap;
import java.util.Map;

/**
 * Tablas para convertir el texto de un PDF a letras normales: las codificaciones de las
 * fuentes sencillas (WinAnsi, MacRoman, Standard) y los nombres de glifos ("aacute" = á).
 */
final class Glifos {
    private Glifos() {}

    /** WinAnsi (la de jsPDF y la de este app): código → letra. "" = código sin letra. */
    static final String[] WIN_ANSI = new String[256];
    static final String[] MAC_ROMAN = new String[256];
    static final String[] ESTANDAR = new String[256];

    private static final Map<String, String> NOMBRES = new HashMap<>();

    /** Nombres de los glifos WinAnsi del 32 al 255, en orden (los huecos son códigos sin letra). */
    private static final String NOMBRES_WIN = "space exclam quotedbl numbersign dollar percent ampersand quotesingle parenleft parenright "
            + "asterisk plus comma hyphen period slash zero one two three four five six seven eight nine colon semicolon less equal "
            + "greater question at A B C D E F G H I J K L M N O P Q R S T U V W X Y Z bracketleft backslash bracketright "
            + "asciicircum underscore grave a b c d e f g h i j k l m n o p q r s t u v w x y z braceleft bar braceright "
            + "asciitilde - Euro - quotesinglbase florin quotedblbase ellipsis dagger daggerdbl circumflex perthousand Scaron "
            + "guilsinglleft OE - Zcaron - - quoteleft quoteright quotedblleft quotedblright bullet endash emdash tilde trademark "
            + "scaron guilsinglright oe - zcaron Ydieresis nbspace exclamdown cent sterling currency yen brokenbar section dieresis "
            + "copyright ordfeminine guillemotleft logicalnot sfthyphen registered macron degree plusminus twosuperior threesuperior "
            + "acute mu paragraph periodcentered cedilla onesuperior ordmasculine guillemotright onequarter onehalf threequarters "
            + "questiondown Agrave Aacute Acircumflex Atilde Adieresis Aring AE Ccedilla Egrave Eacute Ecircumflex Edieresis Igrave "
            + "Iacute Icircumflex Idieresis Eth Ntilde Ograve Oacute Ocircumflex Otilde Odieresis multiply Oslash Ugrave Uacute "
            + "Ucircumflex Udieresis Yacute Thorn germandbls agrave aacute acircumflex atilde adieresis aring ae ccedilla egrave "
            + "eacute ecircumflex edieresis igrave iacute icircumflex idieresis eth ntilde ograve oacute ocircumflex otilde "
            + "odieresis divide oslash ugrave uacute ucircumflex udieresis yacute thorn ydieresis";

    static {
        // WinAnsi = Latin-1 + los 32 de Windows-1252 entre 0x80 y 0x9F
        int[] w80 = {0x20AC, 0, 0x201A, 0x0192, 0x201E, 0x2026, 0x2020, 0x2021, 0x02C6, 0x2030, 0x0160, 0x2039, 0x0152, 0, 0x017D, 0,
                0, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2013, 0x2014, 0x02DC, 0x2122, 0x0161, 0x203A, 0x0153, 0, 0x017E, 0x0178};
        for (int c = 0; c < 256; c++) {
            int u;
            if (c < 32) u = 0;
            else if (c < 0x7F) u = c;
            else if (c == 0x7F) u = 0;
            else if (c < 0xA0) u = w80[c - 0x80];
            else u = c;
            WIN_ANSI[c] = u == 0 ? "" : new String(Character.toChars(u));
        }
        WIN_ANSI[0xA0] = " ";
        WIN_ANSI[0xAD] = "-";

        int[] mac = {0x00C4, 0x00C5, 0x00C7, 0x00C9, 0x00D1, 0x00D6, 0x00DC, 0x00E1, 0x00E0, 0x00E2, 0x00E4, 0x00E3, 0x00E5, 0x00E7, 0x00E9, 0x00E8,
                0x00EA, 0x00EB, 0x00ED, 0x00EC, 0x00EE, 0x00EF, 0x00F1, 0x00F3, 0x00F2, 0x00F4, 0x00F6, 0x00F5, 0x00FA, 0x00F9, 0x00FB, 0x00FC,
                0x2020, 0x00B0, 0x00A2, 0x00A3, 0x00A7, 0x2022, 0x00B6, 0x00DF, 0x00AE, 0x00A9, 0x2122, 0x00B4, 0x00A8, 0x2260, 0x00C6, 0x00D8,
                0x221E, 0x00B1, 0x2264, 0x2265, 0x00A5, 0x00B5, 0x2202, 0x2211, 0x220F, 0x03C0, 0x222B, 0x00AA, 0x00BA, 0x03A9, 0x00E6, 0x00F8,
                0x00BF, 0x00A1, 0x00AC, 0x221A, 0x0192, 0x2248, 0x2206, 0x00AB, 0x00BB, 0x2026, 0x0020, 0x00C0, 0x00C3, 0x00D5, 0x0152, 0x0153,
                0x2013, 0x2014, 0x201C, 0x201D, 0x2018, 0x2019, 0x00F7, 0x25CA, 0x00FF, 0x0178, 0x2044, 0x20AC, 0x2039, 0x203A, 0xFB01, 0xFB02,
                0x2021, 0x00B7, 0x201A, 0x201E, 0x2030, 0x00C2, 0x00CA, 0x00C1, 0x00CB, 0x00C8, 0x00CD, 0x00CE, 0x00CF, 0x00CC, 0x00D3, 0x00D4,
                0, 0x00D2, 0x00DA, 0x00DB, 0x00D9, 0x0131, 0x02C6, 0x02DC, 0x00AF, 0x02D8, 0x02D9, 0x02DA, 0x00B8, 0x02DD, 0x02DB, 0x02C7};
        for (int c = 0; c < 256; c++) {
            int u = c < 32 || c == 0x7F ? 0 : c < 0x80 ? c : mac[c - 0x80];
            MAC_ROMAN[c] = u == 0 ? "" : new String(Character.toChars(u));
        }

        for (int c = 0; c < 256; c++) ESTANDAR[c] = c >= 32 && c < 0x7F ? String.valueOf((char) c) : "";
        ESTANDAR[0x27] = "’";
        ESTANDAR[0x60] = "‘";
        int[][] std = {{0xA1, 0xA1}, {0xA2, 0xA2}, {0xA3, 0xA3}, {0xA4, 0x2044}, {0xA5, 0xA5}, {0xA6, 0x192}, {0xA7, 0xA7}, {0xA8, 0xA4},
                {0xA9, 0x27}, {0xAA, 0x201C}, {0xAB, 0xAB}, {0xAC, 0x2039}, {0xAD, 0x203A}, {0xAE, 0xFB01}, {0xAF, 0xFB02}, {0xB1, 0x2013},
                {0xB2, 0x2020}, {0xB3, 0x2021}, {0xB4, 0xB7}, {0xB6, 0xB6}, {0xB7, 0x2022}, {0xB8, 0x201A}, {0xB9, 0x201E}, {0xBA, 0x201D},
                {0xBB, 0xBB}, {0xBC, 0x2026}, {0xBD, 0x2030}, {0xBF, 0xBF}, {0xD0, 0x2014}, {0xE1, 0xC6}, {0xE3, 0xAA}, {0xE8, 0x141},
                {0xE9, 0xD8}, {0xEA, 0x152}, {0xEB, 0xBA}, {0xF1, 0xE6}, {0xF5, 0x131}, {0xF8, 0x142}, {0xF9, 0xF8}, {0xFA, 0x153}, {0xFB, 0xDF}};
        for (int[] p : std) ESTANDAR[p[0]] = new String(Character.toChars(p[1]));

        String[] nombres = NOMBRES_WIN.split(" ");
        for (int i = 0; i < nombres.length; i++) {
            if (!nombres[i].equals("-")) NOMBRES.put(nombres[i], WIN_ANSI[32 + i]);
        }
        NOMBRES.put("space", " ");
        NOMBRES.put("nbspace", " ");
        NOMBRES.put("sfthyphen", "-");
        NOMBRES.put("fi", "fi");
        NOMBRES.put("fl", "fl");
        NOMBRES.put("ff", "ff");
        NOMBRES.put("ffi", "ffi");
        NOMBRES.put("ffl", "ffl");
        NOMBRES.put("minus", "-");
        NOMBRES.put("fraction", "/");
        NOMBRES.put("dotlessi", "ı");
        NOMBRES.put("Lslash", "Ł");
        NOMBRES.put("lslash", "ł");
        NOMBRES.put("middot", "·");
        NOMBRES.put("ring", "˚");
        NOMBRES.put("breve", "˘");
        NOMBRES.put("dotaccent", "˙");
        NOMBRES.put("hungarumlaut", "˝");
        NOMBRES.put("ogonek", "˛");
        NOMBRES.put("caron", "ˇ");
        NOMBRES.put("quotesingle", "'");
        NOMBRES.put("apostrophe", "'");
        NOMBRES.put("Euro", "€");
        NOMBRES.put("uni00A0", " ");
    }

    /** "aacute" → "á"; "uni00E1" o "u00E1" → "á"; null si no se conoce. */
    static String deNombre(String nombre) {
        if (nombre == null || nombre.isEmpty()) return null;
        String r = NOMBRES.get(nombre);
        if (r != null) return r;
        String n = nombre;
        int punto = n.indexOf('.');
        if (punto > 0) {
            // "a.sc", "one.oldstyle": la letra es la de antes del punto
            r = NOMBRES.get(n.substring(0, punto));
            if (r != null) return r;
            n = n.substring(0, punto);
        }
        try {
            if (n.startsWith("uni") && n.length() >= 7 && (n.length() - 3) % 4 == 0) {
                StringBuilder sb = new StringBuilder();
                for (int i = 3; i < n.length(); i += 4) sb.append((char) Integer.parseInt(n.substring(i, i + 4), 16));
                return sb.toString();
            }
            if (n.startsWith("u") && n.length() >= 5 && n.length() <= 7) {
                int cp = Integer.parseInt(n.substring(1), 16);
                if (Character.isValidCodePoint(cp)) return new String(Character.toChars(cp));
            }
        } catch (NumberFormatException ignorado) {
            // no era hexadecimal
        }
        if (n.length() == 1) return n;
        return null;
    }

    /** Limpia lo que sale de una fuente: ligaduras, espacios raros y caracteres de control. */
    static String limpiar(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            switch (cp) {
                case 0xFB00: sb.append("ff"); continue;
                case 0xFB01: sb.append("fi"); continue;
                case 0xFB02: sb.append("fl"); continue;
                case 0xFB03: sb.append("ffi"); continue;
                case 0xFB04: sb.append("ffl"); continue;
                case 0x00A0: case 0x2007: case 0x202F: case 0x2009: case 0x200A: case 0x2002: case 0x2003: case 0x3000:
                    sb.append(' ');
                    continue;
                case 0x00AD: case 0x200B: case 0x200C: case 0x200D: case 0xFEFF:
                    continue;
                default:
                    break;
            }
            if (cp == '\t' || cp == '\n' || cp == '\r') {
                sb.append(' ');
                continue;
            }
            if (cp < 32 || (cp >= 0x7F && cp < 0xA0)) continue;
            if (cp >= 0xE000 && cp <= 0xF8FF) continue; // área privada: símbolos de fuentes raras
            if (cp == 0xFFFD) continue;
            sb.appendCodePoint(cp);
        }
        return sb.toString();
    }
}
