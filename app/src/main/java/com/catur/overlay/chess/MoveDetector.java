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
        return detect(p, diff, minChange, null);
    }

    /**
     * @param ignore kotak yang diabaikan (mis. tertutup panah overlay kita sendiri); boleh null
     */
    public static int detect(Position p, double[] diff, double minChange, boolean[] ignore) {
        int bestMove = -1;
        double best = -1e18, second = -1e18;
        for (int m : p.legal()) {
            int promo = Move.promo(m);
            if (promo != 0 && promo != Position.Q) continue;   // asumsikan promosi ke menteri
            int from = Move.from(m), to = Move.to(m);
            int type = Math.abs(p.b[from]);
            boolean ep = type == Position.P && to == p.ep && (from & 7) != (to & 7);
            // Pada langkah makan, kotak tujuan sudah berisi bidak sehingga perubahannya lebih kecil.
            boolean capture = p.b[to] != 0 || ep;
            double toMin = capture ? minChange * 0.4 : minChange;
            boolean fromIgn = ignore != null && ignore[from];
            boolean toIgn = ignore != null && ignore[to];
            if (!fromIgn && diff[from] < minChange) continue;
            if (!toIgn && diff[to] < toMin) continue;
            boolean[] expect = new boolean[64];
            expect[from] = true;
            expect[to] = true;
            if (ep) expect[to - 8 * p.side] = true;
            if (type == Position.K && Math.abs(to - from) == 2) {
                if (to > from) { expect[from + 1] = true; expect[from + 3] = true; }
                else { expect[from - 1] = true; expect[from - 4] = true; }
            }
            double score = 0;
            for (int s = 0; s < 64; s++) {
                if (ignore != null && ignore[s]) continue;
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
