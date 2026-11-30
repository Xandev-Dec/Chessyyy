package com.catur.overlay.chess;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Perekam partai: daftar langkah, undo, hasil, dan ekspor PGN. */
public final class Game {
    private final List<Position> positions = new ArrayList<>();
    private final List<Integer> moves = new ArrayList<>();
    private final List<String> sans = new ArrayList<>();
    private final String startFen;

    public Game() { this(Position.START_FEN); }

    public Game(String fen) {
        startFen = fen;
        positions.add(Position.fromFen(fen));
    }

    public Position current() { return positions.get(positions.size() - 1); }
    public int moveCount() { return moves.size(); }
    public int lastMove() { return moves.isEmpty() ? -1 : moves.get(moves.size() - 1); }
    public List<String> sans() { return sans; }

    public boolean play(int move) {
        Position p = current();
        boolean ok = false;
        for (int m : p.legal()) if (m == move) { ok = true; break; }
        if (!ok) return false;
        sans.add(p.san(move));
        moves.add(move);
        positions.add(p.play(move));
        return true;
    }

    public boolean undo() {
        if (moves.isEmpty()) return false;
        moves.remove(moves.size() - 1);
        sans.remove(sans.size() - 1);
        positions.remove(positions.size() - 1);
        return true;
    }

    public void reset() {
        Position first = positions.get(0);
        positions.clear();
        positions.add(first);
        moves.clear();
        sans.clear();
    }

    /** Riwayat langkah tanpa nomor, mis. "e4 e5 Nf3". */
    public String history() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sans.size(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(sans.get(i).replaceAll("[+#]", ""));
        }
        return sb.toString();
    }

    public int repetitions() {
        String key = current().key();
        int n = 0;
        for (Position p : positions) if (p.key().equals(key)) n++;
        return n;
    }

    /** "1-0", "0-1", "1/2-1/2" atau "*" bila belum selesai. */
    public String result() {
        Position p = current();
        if (p.isCheckmate()) return p.side == 1 ? "0-1" : "1-0";
        if (p.isStalemate() || p.insufficientMaterial() || p.half >= 100 || repetitions() >= 3) return "1/2-1/2";
        return "*";
    }

    public String statusText() {
        Position p = current();
        if (p.isCheckmate()) return "Skakmat! " + (p.side == 1 ? "Hitam" : "Putih") + " menang.";
        if (p.isStalemate()) return "Remis: stalemate.";
        if (p.insufficientMaterial()) return "Remis: materi tidak cukup.";
        if (repetitions() >= 3) return "Remis: pengulangan 3 kali.";
        if (p.half >= 100) return "Remis: aturan 50 langkah.";
        return "";
    }

    public String toPgn(String white, String black, String event) {
        StringBuilder sb = new StringBuilder();
        String date = new SimpleDateFormat("yyyy.MM.dd", Locale.US).format(new Date());
        sb.append("[Event \"").append(event).append("\"]\n");
        sb.append("[Site \"Catur Overlay\"]\n");
        sb.append("[Date \"").append(date).append("\"]\n");
        sb.append("[White \"").append(white).append("\"]\n");
        sb.append("[Black \"").append(black).append("\"]\n");
        sb.append("[Result \"").append(result()).append("\"]\n");
        if (!startFen.equals(Position.START_FEN)) {
            sb.append("[SetUp \"1\"]\n[FEN \"").append(startFen).append("\"]\n");
        }
        sb.append('\n');
        Position first = positions.get(0);
        int num = first.full;
        boolean whiteTurn = first.side == 1;
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < sans.size(); i++) {
            String tok;
            if (whiteTurn) tok = num + ". " + sans.get(i);
            else tok = (i == 0 ? num + "... " : "") + sans.get(i);
            if (line.length() + tok.length() + 1 > 78) {
                sb.append(line).append('\n');
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(tok);
            if (!whiteTurn) num++;
            whiteTurn = !whiteTurn;
        }
        sb.append(line);
        if (line.length() > 0) sb.append(' ');
        sb.append(result()).append('\n');
        return sb.toString();
    }
}
