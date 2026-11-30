package com.catur.overlay.chess;

import java.util.Arrays;

/**
 * Posisi catur lengkap dengan aturan resmi (rokade, en passant, promosi).
 * Kotak: indeks = rank*8 + file, a1 = 0, h8 = 63. Putih bernilai positif, hitam negatif.
 */
public final class Position {
    public static final int P = 1, N = 2, B = 3, R = 4, Q = 5, K = 6;
    public static final String START_FEN =
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

    private static final int[] KN_DF = {1, 2, 2, 1, -1, -2, -2, -1};
    private static final int[] KN_DR = {2, 1, -1, -2, -2, -1, 1, 2};
    private static final int[] KG_DF = {1, 1, 1, 0, 0, -1, -1, -1};
    private static final int[] KG_DR = {1, 0, -1, 1, -1, 1, 0, -1};
    private static final int[] DIAG_DF = {1, 1, -1, -1};
    private static final int[] DIAG_DR = {1, -1, 1, -1};
    private static final int[] ORTH_DF = {1, -1, 0, 0};
    private static final int[] ORTH_DR = {0, 0, 1, -1};
    private static final int[] PROMOS = {Q, R, B, N};

    public final int[] b = new int[64];
    public int side = 1;     // 1 = putih jalan, -1 = hitam jalan
    public int castle;       // 1 = K putih, 2 = Q putih, 4 = k hitam, 8 = q hitam
    public int ep = -1;      // kotak en passant atau -1
    public int half = 0;     // jam 50 langkah
    public int full = 1;     // nomor langkah penuh

    public static Position start() { return fromFen(START_FEN); }

    public Position copy() {
        Position p = new Position();
        System.arraycopy(b, 0, p.b, 0, 64);
        p.side = side;
        p.castle = castle;
        p.ep = ep;
        p.half = half;
        p.full = full;
        return p;
    }

    public static Position fromFen(String fen) {
        Position p = new Position();
        String[] t = fen.trim().split("\\s+");
        String[] rows = t[0].split("/");
        for (int i = 0; i < 8; i++) {
            int r = 7 - i, f = 0;
            for (char c : rows[i].toCharArray()) {
                if (Character.isDigit(c)) {
                    f += c - '0';
                } else {
                    int type = "pnbrqk".indexOf(Character.toLowerCase(c)) + 1;
                    p.b[r * 8 + f] = Character.isUpperCase(c) ? type : -type;
                    f++;
                }
            }
        }
        p.side = (t.length > 1 && t[1].equals("b")) ? -1 : 1;
        if (t.length > 2) {
            for (char c : t[2].toCharArray()) {
                if (c == 'K') p.castle |= 1;
                else if (c == 'Q') p.castle |= 2;
                else if (c == 'k') p.castle |= 4;
                else if (c == 'q') p.castle |= 8;
            }
        }
        if (t.length > 3 && !t[3].equals("-")) p.ep = Move.parseSq(t[3]);
        if (t.length > 4) p.half = Integer.parseInt(t[4]);
        if (t.length > 5) p.full = Integer.parseInt(t[5]);
        return p;
    }

    public String toFen() {
        StringBuilder sb = new StringBuilder();
        for (int r = 7; r >= 0; r--) {
            int empty = 0;
            for (int f = 0; f < 8; f++) {
                int v = b[r * 8 + f];
                if (v == 0) {
                    empty++;
                } else {
                    if (empty > 0) { sb.append(empty); empty = 0; }
                    char c = "pnbrqk".charAt(Math.abs(v) - 1);
                    sb.append(v > 0 ? Character.toUpperCase(c) : c);
                }
            }
            if (empty > 0) sb.append(empty);
            if (r > 0) sb.append('/');
        }
        sb.append(side == 1 ? " w " : " b ");
        if (castle == 0) sb.append('-');
        else {
            if ((castle & 1) != 0) sb.append('K');
            if ((castle & 2) != 0) sb.append('Q');
            if ((castle & 4) != 0) sb.append('k');
            if ((castle & 8) != 0) sb.append('q');
        }
        sb.append(' ').append(ep < 0 ? "-" : Move.sq(ep));
        sb.append(' ').append(half).append(' ').append(full);
        return sb.toString();
    }

    /** Kunci posisi untuk deteksi pengulangan (tanpa jam langkah). */
    public String key() {
        String f = toFen();
        int i = f.indexOf(' ', f.indexOf(' ', f.indexOf(' ', f.indexOf(' ') + 1) + 1) + 1);
        return i > 0 ? f.substring(0, i) : f;
    }

    // ---------------------------------------------------------------- serangan

    /** Apakah kotak sq diserang oleh warna 'by' (1 / -1). */
    public boolean attacked(int sq, int by) {
        return minAttacker(sq, by) > 0;
    }

    private static final int[] VAL = {0, 100, 320, 330, 500, 900, 20000};

    /** Nilai bidak penyerang termurah ke kotak sq oleh warna 'by'; 0 jika tidak ada. */
    public int minAttacker(int sq, int by) {
        int f = sq & 7, r = sq >> 3;
        int best = 0;
        int pr = r - by;
        if (pr >= 0 && pr < 8) {
            for (int df = -1; df <= 1; df += 2) {
                int pf = f + df;
                if (pf >= 0 && pf < 8 && b[pr * 8 + pf] == by * P) return VAL[P];
            }
        }
        for (int i = 0; i < 8; i++) {
            int nf = f + KN_DF[i], nr = r + KN_DR[i];
            if (nf >= 0 && nf < 8 && nr >= 0 && nr < 8 && b[nr * 8 + nf] == by * N) {
                best = best == 0 ? VAL[N] : Math.min(best, VAL[N]);
            }
        }
        for (int i = 0; i < 4; i++) {
            int nf = f + DIAG_DF[i], nr = r + DIAG_DR[i];
            while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
                int v = b[nr * 8 + nf];
                if (v != 0) {
                    if (v == by * B) best = best == 0 ? VAL[B] : Math.min(best, VAL[B]);
                    else if (v == by * Q) best = best == 0 ? VAL[Q] : Math.min(best, VAL[Q]);
                    break;
                }
                nf += DIAG_DF[i];
                nr += DIAG_DR[i];
            }
            nf = f + ORTH_DF[i];
            nr = r + ORTH_DR[i];
            while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
                int v = b[nr * 8 + nf];
                if (v != 0) {
                    if (v == by * R) best = best == 0 ? VAL[R] : Math.min(best, VAL[R]);
                    else if (v == by * Q) best = best == 0 ? VAL[Q] : Math.min(best, VAL[Q]);
                    break;
                }
                nf += ORTH_DF[i];
                nr += ORTH_DR[i];
            }
        }
        for (int i = 0; i < 8; i++) {
            int nf = f + KG_DF[i], nr = r + KG_DR[i];
            if (nf >= 0 && nf < 8 && nr >= 0 && nr < 8 && b[nr * 8 + nf] == by * K) {
                best = best == 0 ? VAL[K] : Math.min(best, VAL[K]);
            }
        }
        return best;
    }

    public int kingSquare(int color) {
        for (int i = 0; i < 64; i++) if (b[i] == color * K) return i;
        return -1;
    }

    public boolean inCheck() { return inCheckOf(side); }

    public boolean inCheckOf(int color) {
        int k = kingSquare(color);
        return k >= 0 && attacked(k, -color);
    }

    // ---------------------------------------------------------- pembuatan langkah

    private void add(int[] buf, int[] n, int from, int to, int promo) {
        buf[n[0]++] = Move.make(from, to, promo);
    }

    private int pseudo(int[] buf) {
        int[] n = {0};
        for (int sq = 0; sq < 64; sq++) {
            int v = b[sq];
            if (v == 0 || (v > 0) != (side > 0)) continue;
            int type = Math.abs(v);
            int f = sq & 7, r = sq >> 3;
            switch (type) {
                case P: {
                    int startRank = side == 1 ? 1 : 6;
                    int promoRank = side == 1 ? 7 : 0;
                    int nr = r + side;
                    if (nr >= 0 && nr < 8) {
                        int to = nr * 8 + f;
                        if (b[to] == 0) {
                            if (nr == promoRank) for (int pr : PROMOS) add(buf, n, sq, to, pr);
                            else {
                                add(buf, n, sq, to, 0);
                                if (r == startRank && b[to + 8 * side] == 0) add(buf, n, sq, to + 8 * side, 0);
                            }
                        }
                        for (int df = -1; df <= 1; df += 2) {
                            int nf = f + df;
                            if (nf < 0 || nf > 7) continue;
                            int t2 = nr * 8 + nf;
                            int tv = b[t2];
                            if (tv != 0 && (tv > 0) != (side > 0)) {
                                if (nr == promoRank) for (int pr : PROMOS) add(buf, n, sq, t2, pr);
                                else add(buf, n, sq, t2, 0);
                            } else if (tv == 0 && t2 == ep) {
                                add(buf, n, sq, t2, 0);
                            }
                        }
                    }
                    break;
                }
                case N:
                    for (int i = 0; i < 8; i++) step(buf, n, sq, f + KN_DF[i], r + KN_DR[i]);
                    break;
                case K:
                    for (int i = 0; i < 8; i++) step(buf, n, sq, f + KG_DF[i], r + KG_DR[i]);
                    castling(buf, n, sq);
                    break;
                case B:
                    slide(buf, n, sq, DIAG_DF, DIAG_DR);
                    break;
                case R:
                    slide(buf, n, sq, ORTH_DF, ORTH_DR);
                    break;
                case Q:
                    slide(buf, n, sq, DIAG_DF, DIAG_DR);
                    slide(buf, n, sq, ORTH_DF, ORTH_DR);
                    break;
                default:
                    break;
            }
        }
        return n[0];
    }

    private void step(int[] buf, int[] n, int from, int nf, int nr) {
        if (nf < 0 || nf > 7 || nr < 0 || nr > 7) return;
        int to = nr * 8 + nf;
        int tv = b[to];
        if (tv == 0 || (tv > 0) != (side > 0)) add(buf, n, from, to, 0);
    }

    private void slide(int[] buf, int[] n, int from, int[] dfs, int[] drs) {
        int f0 = from & 7, r0 = from >> 3;
        for (int i = 0; i < 4; i++) {
            int nf = f0 + dfs[i], nr = r0 + drs[i];
            while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
                int to = nr * 8 + nf;
                int tv = b[to];
                if (tv == 0) add(buf, n, from, to, 0);
                else {
                    if ((tv > 0) != (side > 0)) add(buf, n, from, to, 0);
                    break;
                }
                nf += dfs[i];
                nr += drs[i];
            }
        }
    }

    private void castling(int[] buf, int[] n, int sq) {
        int base = side == 1 ? 0 : 56;
        if (sq != base + 4) return;
        int kBit = side == 1 ? 1 : 4;
        int qBit = side == 1 ? 2 : 8;
        if ((castle & (kBit | qBit)) == 0) return;
        if (attacked(sq, -side)) return;
        if ((castle & kBit) != 0 && b[base + 5] == 0 && b[base + 6] == 0
                && b[base + 7] == side * R
                && !attacked(base + 5, -side) && !attacked(base + 6, -side)) {
            add(buf, n, sq, base + 6, 0);
        }
        if ((castle & qBit) != 0 && b[base + 1] == 0 && b[base + 2] == 0 && b[base + 3] == 0
                && b[base] == side * R
                && !attacked(base + 3, -side) && !attacked(base + 2, -side)) {
            add(buf, n, sq, base + 2, 0);
        }
    }

    /** Semua langkah legal. */
    public int[] legal() {
        int[] buf = new int[256];
        int n = pseudo(buf);
        int[] out = new int[n];
        int c = 0;
        for (int i = 0; i < n; i++) {
            Position q = play(buf[i]);
            if (!q.inCheckOf(side)) out[c++] = buf[i];
        }
        return Arrays.copyOf(out, c);
    }

    /** Lakukan langkah (diasumsikan legal) dan kembalikan posisi baru. */
    public Position play(int m) {
        Position q = copy();
        int from = Move.from(m), to = Move.to(m), promo = Move.promo(m);
        int pc = b[from];
        int cap = b[to];
        int type = Math.abs(pc);
        q.b[to] = pc;
        q.b[from] = 0;
        q.ep = -1;
        if (type == P) {
            if (to == ep && cap == 0 && (from & 7) != (to & 7)) q.b[to - 8 * side] = 0;
            if (promo != 0) q.b[to] = side * promo;
            if (Math.abs(to - from) == 16) q.ep = (from + to) / 2;
        }
        if (type == K) {
            q.castle &= side == 1 ? ~3 : ~12;
            if (Math.abs(to - from) == 2) {
                if (to > from) { q.b[from + 1] = q.b[from + 3]; q.b[from + 3] = 0; }
                else { q.b[from - 1] = q.b[from - 4]; q.b[from - 4] = 0; }
            }
        }
        if (from == 0 || to == 0) q.castle &= ~2;
        if (from == 7 || to == 7) q.castle &= ~1;
        if (from == 56 || to == 56) q.castle &= ~8;
        if (from == 63 || to == 63) q.castle &= ~4;
        q.half = (type == P || cap != 0) ? 0 : half + 1;
        if (side == -1) q.full = full + 1;
        q.side = -side;
        return q;
    }

    // ------------------------------------------------------------------ status

    public boolean isCheckmate() { return inCheck() && legal().length == 0; }
    public boolean isStalemate() { return !inCheck() && legal().length == 0; }

    public boolean insufficientMaterial() {
        int minors = 0;
        for (int i = 0; i < 64; i++) {
            int t = Math.abs(b[i]);
            if (t == P || t == R || t == Q) return false;
            if (t == N || t == B) minors++;
        }
        return minors <= 1;
    }

    // --------------------------------------------------------------- notasi

    public int parseUci(String s) {
        if (s == null || s.length() < 4) return -1;
        int from = Move.parseSq(s.substring(0, 2));
        int to = Move.parseSq(s.substring(2, 4));
        int promo = s.length() > 4 ? "  nbrqk".indexOf(Character.toLowerCase(s.charAt(4))) : 0;
        if (from < 0 || to < 0) return -1;
        for (int m : legal()) {
            if (Move.from(m) == from && Move.to(m) == to && Move.promo(m) == promo) return m;
        }
        return -1;
    }

    public int parseSan(String san) {
        String clean = san.replaceAll("[+#!?]", "");
        int[] moves = legal();
        for (int m : moves) {
            if (san(m, moves).replaceAll("[+#]", "").equals(clean)) return m;
        }
        return -1;
    }

    public String san(int m) { return san(m, legal()); }

    private String san(int m, int[] legalMoves) {
        int from = Move.from(m), to = Move.to(m);
        int pc = b[from];
        int type = Math.abs(pc);
        StringBuilder sb = new StringBuilder();
        if (type == K && Math.abs(to - from) == 2) {
            sb.append(to > from ? "O-O" : "O-O-O");
        } else {
            boolean capture = b[to] != 0 || (type == P && (from & 7) != (to & 7));
            if (type != P) {
                sb.append(" PNBRQK".charAt(type));
                boolean sameFile = false, sameRank = false, other = false;
                for (int o : legalMoves) {
                    if (o == m) continue;
                    int of = Move.from(o);
                    if (Move.to(o) == to && Math.abs(b[of]) == type && of != from) {
                        other = true;
                        if ((of & 7) == (from & 7)) sameFile = true;
                        if ((of >> 3) == (from >> 3)) sameRank = true;
                    }
                }
                if (other) {
                    if (!sameFile) sb.append((char) ('a' + (from & 7)));
                    else if (!sameRank) sb.append((char) ('1' + (from >> 3)));
                    else sb.append(Move.sq(from));
                }
            } else if (capture) {
                sb.append((char) ('a' + (from & 7)));
            }
            if (capture) sb.append('x');
            sb.append(Move.sq(to));
            if (Move.promo(m) != 0) sb.append('=').append(" PNBRQK".charAt(Move.promo(m)));
        }
        Position q = play(m);
        if (q.inCheck()) sb.append(q.legal().length == 0 ? '#' : '+');
        return sb.toString();
    }

    public long perft(int depth) {
        if (depth == 0) return 1;
        long total = 0;
        for (int m : legal()) total += play(m).perft(depth - 1);
        return total;
    }
}
