package com.catur.overlay.chess;

/** Antarmuka mesin analisis: Stockfish (UCI) atau mesin Java cadangan. */
public interface Analyzer {
    /** Analisis posisi selama kira-kira ms milidetik; multiPv = jumlah baris terbaik. */
    Engine.Result analyze(Position p, int maxDepth, long ms, int multiPv);

    /** Hentikan analisis yang sedang berjalan (aman dipanggil dari thread lain). */
    void stop();
}
