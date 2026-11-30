package com.catur.overlay.chess;

/**
 * Menebak langkah yang baru dimainkan dari perubahan tampilan tiap kotak di layar.
 * Tidak perlu mengenali jenis bidak: posisi sebelumnya sudah diketahui,
 * jadi cukup mencari langkah legal yang paling cocok dengan kotak yang berubah.
 */
public final class MoveDetector {
    private MoveDetector() {}

    /** Selisih di bawah ini dianggap derau (mis. sorotan langkah terakhir). */
    public static final double NOISE = 8.0;

    /**
     * @param diff perubahan rata-rata tiap kotak (indeks 0..63, a1 = 0), skala 0..255
     * @param minChange kotak asal dan tujuan harus berubah setidaknya sebesar ini
     * @return langkah terbaik atau -1 bila tidak yakin
     */
    public static int detect(Position p, double[] diff, double minChange) {
        int bestMove = -1;
        double best = -1e18, second = -1e18;
        for (int m : p.legal()) {
            int promo = Move.promo(m);
            if (promo != 0 && promo != Position.Q) continue;   // asumsikan promosi ke menteri
            int from = Move.from(m), to = Move.to(m);
            if (diff[from] < minChange || diff[to] < minChange) continue;
            boolean[] expect = new boolean[64];
            expect[from] = true;
            expect[to] = true;
            int type = Math.abs(p.b[from]);
            if (type == Position.P && to == p.ep && (from & 7) != (to & 7)) expect[to - 8 * p.side] = true;
            if (type == Position.K && Math.abs(to - from) == 2) {
                if (to > from) { expect[from + 1] = true; expect[from + 3] = true; }
                else { expect[from - 1] = true; expect[from - 4] = true; }
            }
            double score = 0;
            for (int s = 0; s < 64; s++) {
                if (expect[s]) score += diff[s] - NOISE;
                else score -= Math.max(0, diff[s] - NOISE);
            }
            if (score > best) { second = best; best = score; bestMove = m; }
            else if (score > second) second = score;
        }
        if (bestMove < 0) return -1;
        if (best < 2 * (minChange - NOISE) * 0.5) return -1;
        if (second > -1e17 && best - second < 6.0) return -1;
        return bestMove;
    }
}
