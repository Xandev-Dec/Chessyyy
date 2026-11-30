package com.catur.overlay.chess;

/** Langkah dikodekan dalam satu int: from | to<<6 | promo<<12. */
public final class Move {
    private Move() {}

    public static int make(int from, int to, int promo) {
        return from | (to << 6) | (promo << 12);
    }

    public static int from(int m) { return m & 63; }
    public static int to(int m) { return (m >> 6) & 63; }
    public static int promo(int m) { return (m >> 12) & 7; }

    public static String sq(int s) {
        return "" + (char) ('a' + (s & 7)) + (char) ('1' + (s >> 3));
    }

    public static int parseSq(String s) {
        if (s == null || s.length() < 2) return -1;
        int f = s.charAt(0) - 'a';
        int r = s.charAt(1) - '1';
        if (f < 0 || f > 7 || r < 0 || r > 7) return -1;
        return r * 8 + f;
    }

    public static String uci(int m) {
        String s = sq(from(m)) + sq(to(m));
        int p = promo(m);
        if (p != 0) s += "  nbrqk".charAt(p);
        return s;
    }
}
