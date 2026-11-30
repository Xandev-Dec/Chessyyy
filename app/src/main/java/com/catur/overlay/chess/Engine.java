package com.catur.overlay.chess;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Mesin catur sederhana namun kuat untuk analisis di ponsel:
 * negamax alpha-beta, iterative deepening, quiescence search, ekstensi skak,
 * urutan langkah MVV-LVA dan evaluasi material + piece-square table.
 */
public final class Engine implements Analyzer {
    public static final int MATE = 30000;
    private static final int INF = 1_000_000;
    private static final int MAXPLY = 64;
    private static final int[] VAL = {0, 100, 320, 330, 500, 900, 20000};

    public static final class Line {
        public int move;
        public int score;          // sentipion, dari sudut pandang pemain yang jalan
        public List<Integer> pv = new ArrayList<>();
    }

    public static final class Result {
        public int depth;
        public long nodes;
        public long millis;
        public List<Line> lines = new ArrayList<>();   // terbaik di indeks 0

        public Line best() { return lines.isEmpty() ? null : lines.get(0); }
    }

    private long deadline;
    private volatile boolean stopFlag;
    private boolean timeUp;
    private long nodes;
    private final int[][] pvTable = new int[MAXPLY + 2][MAXPLY + 2];
    private final int[] pvLen = new int[MAXPLY + 2];

    /** Hentikan analisis yang sedang berjalan dari thread lain. */
    @Override public void stop() { stopFlag = true; }

    @Override public Result analyze(Position root, int maxDepth, long timeMs, int multiPv) {
        long start = System.currentTimeMillis();
        deadline = start + timeMs;
        stopFlag = false;
        timeUp = false;
        nodes = 0;
        Result best = new Result();
        int[] moves = root.legal();
        if (moves.length == 0) return best;
        if (multiPv < 1) multiPv = 1;

        List<Integer> order = new ArrayList<>();
        for (int m : moves) order.add(m);

        for (int depth = 1; depth <= maxDepth; depth++) {
            List<Line> lines = new ArrayList<>();
            for (int m : order) {
                Position child = root.play(m);
                int alpha = lines.size() >= multiPv ? lines.get(multiPv - 1).score : -INF;
                // jendela penuh bila belum ada multiPv baris; selain itu alpha = skor baris ke-k
                int score = -search(child, depth - 1, -INF, -alpha, 1);
                if (timeUp) break;
                if (score <= alpha && lines.size() >= multiPv) continue;
                Line l = new Line();
                l.move = m;
                l.score = score;
                l.pv.add(m);
                for (int i = 1; i < pvLen[1]; i++) l.pv.add(pvTable[1][i]);
                lines.add(l);
                Collections.sort(lines, new Comparator<Line>() {
                    @Override public int compare(Line a, Line b) { return Integer.compare(b.score, a.score); }
                });
                if (lines.size() > multiPv) lines.remove(lines.size() - 1);
            }
            if (timeUp) {
                if (depth == 1 && !lines.isEmpty() && best.lines.isEmpty()) {
                    best.depth = 1;
                    best.lines = lines;
                }
                break;
            }
            best.depth = depth;
            best.lines = lines;
            order.clear();
            for (Line l : lines) order.add(l.move);
            for (int m : moves) if (!order.contains(m)) order.add(m);
            if (!lines.isEmpty() && Math.abs(lines.get(0).score) > MATE - 100) break; // mat ditemukan
            if (System.currentTimeMillis() - start > timeMs * 6 / 10) break;
        }
        if (best.lines.isEmpty()) {          // darurat: waktu habis sebelum iterasi pertama selesai
            Line l = new Line();
            l.move = moves[0];
            l.pv.add(moves[0]);
            best.lines.add(l);
        }
        best.nodes = nodes;
        best.millis = System.currentTimeMillis() - start;
        return best;
    }

    private void tick() {
        if ((++nodes & 1023) == 0) {
            if (stopFlag || System.currentTimeMillis() > deadline) timeUp = true;
        }
    }

    private int search(Position p, int depth, int alpha, int beta, int ply) {
        pvLen[ply] = ply;
        tick();
        if (timeUp) return 0;
        if (ply >= MAXPLY - 1) return eval(p);
        if (p.half >= 100) return 0;
        boolean inCheck = p.inCheck();
        if (inCheck) depth++;
        if (depth <= 0) return quiesce(p, alpha, beta, ply);
        int[] moves = p.legal();
        if (moves.length == 0) return inCheck ? -MATE + ply : 0;
        sortMoves(moves, p);
        for (int m : moves) {
            Position q = p.play(m);
            int score = -search(q, depth - 1, -beta, -alpha, ply + 1);
            if (timeUp) return 0;
            if (score >= beta) return beta;
            if (score > alpha) {
                alpha = score;
                pvTable[ply][ply] = m;
                for (int i = ply + 1; i < pvLen[ply + 1]; i++) pvTable[ply][i] = pvTable[ply + 1][i];
                pvLen[ply] = Math.max(pvLen[ply + 1], ply + 1);
            }
        }
        return alpha;
    }

    private int quiesce(Position p, int alpha, int beta, int ply) {
        pvLen[ply] = ply;
        tick();
        if (timeUp) return 0;
        int stand = eval(p);
        if (ply >= MAXPLY - 1) return stand;
        if (stand >= beta) return beta;
        if (stand > alpha) alpha = stand;
        int[] moves = p.legal();
        sortMoves(moves, p);
        for (int m : moves) {
            boolean tactical = p.b[Move.to(m)] != 0 || Move.promo(m) != 0
                    || (Math.abs(p.b[Move.from(m)]) == Position.P && Move.to(m) == p.ep);
            if (!tactical) continue;
            Position q = p.play(m);
            int score = -quiesce(q, -beta, -alpha, ply + 1);
            if (timeUp) return 0;
            if (score >= beta) return beta;
            if (score > alpha) alpha = score;
        }
        return alpha;
    }

    private void sortMoves(int[] moves, Position p) {
        int n = moves.length;
        int[] keys = new int[n];
        for (int i = 0; i < n; i++) {
            int m = moves[i];
            int victim = Math.abs(p.b[Move.to(m)]);
            int attacker = Math.abs(p.b[Move.from(m)]);
            int k = 0;
            if (victim != 0) k = 10000 + 10 * VAL[victim] - VAL[attacker] / 10;
            else if (attacker == Position.P && Move.to(m) == p.ep) k = 10000 + 900;
            if (Move.promo(m) != 0) k += 9000 + VAL[Move.promo(m)];
            keys[i] = k;
        }
        for (int i = 1; i < n; i++) {   // insertion sort menurun
            int km = keys[i], mm = moves[i], j = i - 1;
            while (j >= 0 && keys[j] < km) { keys[j + 1] = keys[j]; moves[j + 1] = moves[j]; j--; }
            keys[j + 1] = km;
            moves[j + 1] = mm;
        }
    }

    // ---------------------------------------------------------------- evaluasi

    private static final int[] PST_P = {
            0, 0, 0, 0, 0, 0, 0, 0,
            50, 50, 50, 50, 50, 50, 50, 50,
            10, 10, 20, 30, 30, 20, 10, 10,
            5, 5, 10, 25, 25, 10, 5, 5,
            0, 0, 0, 20, 20, 0, 0, 0,
            5, -5, -10, 0, 0, -10, -5, 5,
            5, 10, 10, -20, -20, 10, 10, 5,
            0, 0, 0, 0, 0, 0, 0, 0};
    private static final int[] PST_N = {
            -50, -40, -30, -30, -30, -30, -40, -50,
            -40, -20, 0, 0, 0, 0, -20, -40,
            -30, 0, 10, 15, 15, 10, 0, -30,
            -30, 5, 15, 20, 20, 15, 5, -30,
            -30, 0, 15, 20, 20, 15, 0, -30,
            -30, 5, 10, 15, 15, 10, 5, -30,
            -40, -20, 0, 5, 5, 0, -20, -40,
            -50, -40, -30, -30, -30, -30, -40, -50};
    private static final int[] PST_B = {
            -20, -10, -10, -10, -10, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 10, 10, 5, 0, -10,
            -10, 5, 5, 10, 10, 5, 5, -10,
            -10, 0, 10, 10, 10, 10, 0, -10,
            -10, 10, 10, 10, 10, 10, 10, -10,
            -10, 5, 0, 0, 0, 0, 5, -10,
            -20, -10, -10, -10, -10, -10, -10, -20};
    private static final int[] PST_R = {
            0, 0, 0, 0, 0, 0, 0, 0,
            5, 10, 10, 10, 10, 10, 10, 5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            -5, 0, 0, 0, 0, 0, 0, -5,
            0, 0, 0, 5, 5, 0, 0, 0};
    private static final int[] PST_Q = {
            -20, -10, -10, -5, -5, -10, -10, -20,
            -10, 0, 0, 0, 0, 0, 0, -10,
            -10, 0, 5, 5, 5, 5, 0, -10,
            -5, 0, 5, 5, 5, 5, 0, -5,
            0, 0, 5, 5, 5, 5, 0, -5,
            -10, 5, 5, 5, 5, 5, 0, -10,
            -10, 0, 5, 0, 0, 0, 0, -10,
            -20, -10, -10, -5, -5, -10, -10, -20};
    private static final int[] PST_K_MID = {
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -20, -30, -30, -40, -40, -30, -30, -20,
            -10, -20, -20, -20, -20, -20, -20, -10,
            20, 20, 0, 0, 0, 0, 20, 20,
            20, 30, 10, 0, 0, 10, 30, 20};
    private static final int[] PST_K_END = {
            -50, -40, -30, -20, -20, -30, -40, -50,
            -30, -20, -10, 0, 0, -10, -20, -30,
            -30, -10, 20, 30, 30, 20, -10, -30,
            -30, -10, 30, 40, 40, 30, -10, -30,
            -30, -10, 30, 40, 40, 30, -10, -30,
            -30, -10, 20, 30, 30, 20, -10, -30,
            -30, -30, 0, 0, 0, 0, -30, -30,
            -50, -30, -30, -30, -30, -30, -30, -50};

    /** Jumlah materi non-bidak non-raja kedua pihak (untuk menentukan fase). */
    public static int nonPawnMaterial(Position p) {
        int s = 0;
        for (int i = 0; i < 64; i++) {
            int t = Math.abs(p.b[i]);
            if (t >= Position.N && t <= Position.Q) s += VAL[t];
        }
        return s;
    }

    /** Evaluasi statis dalam sentipion dari sudut pandang pemain yang jalan. */
    public static int eval(Position p) {
        boolean endgame = nonPawnMaterial(p) <= 2600;
        int score = 0;
        int[] pawnsFile = new int[16];   // jumlah bidak per kolom: [0..7] putih, [8..15] hitam
        int bishopsW = 0, bishopsB = 0;
        for (int sq = 0; sq < 64; sq++) {
            int v = p.b[sq];
            if (v == 0) continue;
            int type = Math.abs(v);
            int color = v > 0 ? 1 : -1;
            int idx = color == 1 ? ((7 - (sq >> 3)) * 8 + (sq & 7)) : ((sq >> 3) * 8 + (sq & 7));
            int pst;
            switch (type) {
                case Position.P: pst = PST_P[idx]; pawnsFile[(color == 1 ? 0 : 8) + (sq & 7)]++; break;
                case Position.N: pst = PST_N[idx]; break;
                case Position.B: pst = PST_B[idx]; if (color == 1) bishopsW++; else bishopsB++; break;
                case Position.R: pst = PST_R[idx]; break;
                case Position.Q: pst = PST_Q[idx]; break;
                default: pst = endgame ? PST_K_END[idx] : PST_K_MID[idx]; break;
            }
            int val = type == Position.K ? 0 : VAL[type];
            score += color * (val + pst);
        }
        if (bishopsW >= 2) score += 30;
        if (bishopsB >= 2) score -= 30;
        for (int f = 0; f < 8; f++) {
            for (int c = 0; c < 2; c++) {
                int n = pawnsFile[c * 8 + f];
                int sign = c == 0 ? 1 : -1;
                if (n > 1) score -= sign * 15 * (n - 1);                          // bidak ganda
                boolean left = f > 0 && pawnsFile[c * 8 + f - 1] > 0;
                boolean right = f < 7 && pawnsFile[c * 8 + f + 1] > 0;
                if (n > 0 && !left && !right) score -= sign * 12;                  // bidak terisolasi
            }
        }
        return p.side == 1 ? score : -score;
    }

    /** Ubah skor ke teks, mis. "+0.35" atau "M3". */
    public static String scoreText(int cp, int sideToMove) {
        int white = sideToMove == 1 ? cp : -cp;
        if (Math.abs(cp) > MATE - 100) {
            int n = (MATE - Math.abs(cp) + 1) / 2;
            return (white > 0 ? "+M" : "-M") + n;
        }
        return String.format(java.util.Locale.US, "%+.2f", white / 100.0);
    }

    /** Peluang menang (0..1) untuk putih berdasarkan skor. */
    public static double whiteWinChance(int cp, int sideToMove) {
        int white = sideToMove == 1 ? cp : -cp;
        return 1.0 / (1.0 + Math.pow(10, -white / 400.0));
    }
}
