package com.catur.overlay.chess;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Penjelasan posisi dalam bahasa Indonesia: fase, pembukaan, ancaman, struktur, saran. */
public final class Insight {
    private Insight() {}

    private static final String[] NAMES = {"", "Bidak", "Kuda", "Gajah", "Benteng", "Menteri", "Raja"};
    private static final int[] VAL = {0, 100, 320, 330, 500, 900, 20000};

    private static final String[][] BOOK = {
            {"e4 e5 Nf3 Nc6 Bb5", "Ruy Lopez", "Tekan kuda c6, rencanakan rokade lalu d4."},
            {"e4 e5 Nf3 Nc6 Bc4", "Italian Game", "Incar f7, siapkan c3 dan d4 untuk menguasai pusat."},
            {"e4 e5 Nf3 Nc6 d4", "Scotch Game", "Buka pusat lebih awal, kembangkan bidak ringan dengan cepat."},
            {"e4 e5 Nf3 Nf6", "Petrov Defence", "Pertahanan solid; hindari menyalin langkah secara buta."},
            {"e4 e5 f4", "King's Gambit", "Gambit tajam; waspadai keselamatan raja."},
            {"e4 e5", "Open Game", "Kembangkan kuda dan gajah, kuasai pusat, rokade cepat."},
            {"e4 c5", "Sicilian Defence", "Hitam bermain asimetris dan tajam; putih biasanya menyerang di sisi raja."},
            {"e4 e6", "French Defence", "Struktur solid; hitam mencari serangan balik dengan c5 dan f6."},
            {"e4 c6", "Caro-Kann", "Sangat solid; keluarkan gajah c8 sebelum e6."},
            {"e4 d5", "Scandinavian", "Menteri keluar awal; jangan buang tempo."},
            {"e4 d6", "Pirc/Modern", "Biarkan putih membangun pusat lalu serang dengan c5/e5."},
            {"e4", "King's Pawn Opening", "Buka jalur gajah dan menteri; kuasai pusat."},
            {"d4 d5 c4", "Queen's Gambit", "Tekan pusat hitam; bidak c bisa direbut kembali."},
            {"d4 Nf6 c4 g6", "King's Indian / Grünfeld", "Hitam menyerang pusat putih dari jauh."},
            {"d4 Nf6 c4 e6", "Nimzo/Queen's Indian", "Kuasai e4, rokade, lalu serang pusat."},
            {"d4 f5", "Dutch Defence", "Kuasai e4 tapi hati-hati dengan diagonal raja."},
            {"d4 d5", "Closed Game", "Main posisional; bidak c dan kuda f3 jadi kunci."},
            {"d4", "Queen's Pawn Opening", "Pusat padat; kembangkan kuda sebelum gajah."},
            {"c4", "English Opening", "Kuasai d5 dari sayap, fleksibel."},
            {"Nf3", "Réti / Zukertort", "Fleksibel; tunda keputusan bidak pusat."},
    };

    public static String[] openingInfo(String history) {
        String h = history.trim() + " ";
        for (String[] e : BOOK) {
            if (h.startsWith(e[0] + " ")) return e;
        }
        return null;
    }

    public static String phase(Position p) {
        int mat = Engine.nonPawnMaterial(p);
        if (mat <= 2600) return "Akhir permainan";
        if (p.full <= 10 && mat >= 5000) return "Pembukaan";
        return "Tengah permainan";
    }

    public static List<String> describe(Position p, Engine.Result r, String history) {
        List<String> out = new ArrayList<>();
        String ph = phase(p);
        boolean endgame = ph.equals("Akhir permainan");
        String[] op = openingInfo(history);
        if (ph.equals("Pembukaan") && op != null) {
            out.add("Fase: Pembukaan, " + op[1] + ". " + op[2]);
        } else {
            out.add("Fase: " + ph + ".");
        }

        int white = 0, black = 0;
        for (int i = 0; i < 64; i++) {
            int v = p.b[i];
            int t = Math.abs(v);
            if (t == 0 || t == Position.K) continue;
            if (v > 0) white += VAL[t]; else black += VAL[t];
        }
        int diff = (white - black) * p.side;
        if (Math.abs(diff) < 50) out.add("Materi: seimbang.");
        else out.add(String.format(Locale.US, "Materi: Anda %s %.1f poin bidak.",
                diff > 0 ? "unggul" : "tertinggal", Math.abs(diff) / 100.0));

        if (p.inCheck()) out.add("SKAK! Anda harus keluar dari skak.");

        if (r != null && r.best() != null) {
            Engine.Line best = r.best();
            out.add("Alasan langkah terbaik: " + explainMove(p, best.move));
            out.add("Peluang menang putih: " + Math.round(Engine.whiteWinChance(best.score, p.side) * 100) + "%");
        }

        threats(p, p.side, out, "Waspada: ", true);
        threats(p, -p.side, out, "Peluang serang: ", false);

        kingSafety(p, endgame, out);
        passedPawns(p, out);

        switch (ph) {
            case "Pembukaan":
                out.add("Saran: kuasai pusat (e4/d4), kembangkan kuda dan gajah, rokade cepat, "
                        + "jangan gerakkan menteri terlalu dini dan jangan ulang gerakan bidak yang sama.");
                break;
            case "Akhir permainan":
                out.add("Saran: aktifkan raja, ciptakan bidak lolos, tukar bidak saat unggul "
                        + "dan jaga oposisi raja.");
                break;
            default:
                out.add("Saran: cari taktik (garpu, tusuk, pin), aktifkan benteng di kolom terbuka, "
                        + "perbaiki bidak terlemah, dan serang raja lawan bila perisainya rapuh.");
        }
        return out;
    }

    public static String explainMove(Position p, int m) {
        int from = Move.from(m), to = Move.to(m);
        int type = Math.abs(p.b[from]);
        List<String> why = new ArrayList<>();
        int victim = Math.abs(p.b[to]);
        boolean ep = type == Position.P && to == p.ep && (from & 7) != (to & 7);
        if (victim != 0) why.add("menangkap " + NAMES[victim].toLowerCase(Locale.ROOT) + " lawan");
        else if (ep) why.add("menangkap bidak en passant");
        if (Move.promo(m) != 0) why.add("promosi bidak");
        if (type == Position.K && Math.abs(to - from) == 2) why.add("rokade: raja aman dan benteng aktif");
        Position q = p.play(m);
        if (q.inCheck()) why.add(q.legal().length == 0 ? "skakmat" : "memberi skak");
        if (why.isEmpty()) {
            int f = to & 7, r = to >> 3;
            boolean center = f >= 2 && f <= 5 && r >= 2 && r <= 5;
            int homeRank = p.side == 1 ? 0 : 7;
            if ((type == Position.N || type == Position.B) && (from >> 3) == homeRank) why.add("mengembangkan bidak ringan");
            else if (center) why.add("menguasai/menekan pusat");
            else if (q.minAttacker(to, p.side) > 0 && p.minAttacker(from, -p.side) > 0) why.add("menyelamatkan bidak yang terancam");
            else why.add("memperbaiki posisi bidak");
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < why.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(why.get(i));
        }
        String s = sb.toString();
        return Character.toUpperCase(s.charAt(0)) + s.substring(1) + ".";
    }

    private static void threats(Position p, int color, List<String> out, String prefix, boolean mine) {
        List<String> items = new ArrayList<>();
        for (int sq = 0; sq < 64; sq++) {
            int v = p.b[sq];
            if (v == 0 || (v > 0 ? 1 : -1) != color) continue;
            int t = Math.abs(v);
            if (t == Position.K) continue;
            int att = p.minAttacker(sq, -color);
            if (att == 0) continue;
            int def = p.minAttacker(sq, color);
            if (def == 0) items.add(NAMES[t] + " " + Move.sq(sq) + " tanpa pelindung");
            else if (att < VAL[t]) items.add(NAMES[t] + " " + Move.sq(sq) + " bisa ditukar rugi");
        }
        if (items.isEmpty()) return;
        StringBuilder sb = new StringBuilder(prefix);
        int n = Math.min(items.size(), 4);
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append("; ");
            sb.append(items.get(i));
        }
        sb.append('.');
        out.add(sb.toString());
    }

    private static void kingSafety(Position p, boolean endgame, List<String> out) {
        if (endgame) return;
        int color = p.side;
        int k = p.kingSquare(color);
        if (k < 0) return;
        int home = color == 1 ? 4 : 60;
        int rights = color == 1 ? (p.castle & 3) : (p.castle & 12);
        if (k == home && rights != 0) {
            out.add("Raja Anda belum rokade; pertimbangkan rokade segera.");
            return;
        }
        int f = k & 7, r = k >> 3;
        int shield = 0;
        for (int df = -1; df <= 1; df++) {
            int nf = f + df;
            if (nf < 0 || nf > 7) continue;
            for (int dr = 1; dr <= 2; dr++) {
                int nr = r + dr * color;
                if (nr < 0 || nr > 7) continue;
                if (p.b[nr * 8 + nf] == color * Position.P) { shield++; break; }
            }
        }
        if (shield <= 1) out.add("Perisai bidak di depan raja Anda tipis; hati-hati serangan.");
    }

    private static void passedPawns(Position p, List<String> out) {
        List<String> mine = new ArrayList<>();
        for (int sq = 0; sq < 64; sq++) {
            if (p.b[sq] != p.side * Position.P) continue;
            int f = sq & 7, r = sq >> 3;
            boolean passed = true;
            for (int df = -1; df <= 1 && passed; df++) {
                int nf = f + df;
                if (nf < 0 || nf > 7) continue;
                for (int nr = r + p.side; nr >= 0 && nr < 8; nr += p.side) {
                    if (p.b[nr * 8 + nf] == -p.side * Position.P) { passed = false; break; }
                }
            }
            if (passed) mine.add(Move.sq(sq));
        }
        if (!mine.isEmpty()) {
            StringBuilder sb = new StringBuilder("Bidak lolos Anda: ");
            for (int i = 0; i < mine.size() && i < 3; i++) {
                if (i > 0) sb.append(", ");
                sb.append(mine.get(i));
            }
            sb.append(" (dorong dengan dukungan).");
            out.add(sb.toString());
        }
    }
}
