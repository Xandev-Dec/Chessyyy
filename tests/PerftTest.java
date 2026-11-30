import com.catur.overlay.chess.*;

/** Uji aturan catur (perft) dan mesin; keluar dengan kode 1 bila ada yang gagal. */
public class PerftTest {
    static int fails = 0;

    static void perft(String name, String fen, int d, long exp) {
        long n = Position.fromFen(fen).perft(d);
        boolean ok = n == exp;
        if (!ok) fails++;
        System.out.println((ok ? "OK   " : "FAIL ") + name + " d" + d + " = " + n + " (harus " + exp + ")");
    }

    static void best(String name, String fen, int depth, long ms, String expect) {
        Position p = Position.fromFen(fen);
        Engine.Result r = new Engine().analyze(p, depth, ms, 1);
        String got = p.san(r.best().move);
        boolean ok = got.equals(expect);
        if (!ok) fails++;
        System.out.println((ok ? "OK   " : "FAIL ") + name + ": " + got + " (harus " + expect + ")");
    }

    public static void main(String[] a) {
        perft("awal", Position.START_FEN, 4, 197281);
        perft("kiwipete", "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 3, 97862);
        perft("posisi3", "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 4, 43238);
        perft("posisi4", "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 3, 9467);
        perft("posisi5", "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 3, 62379);
        best("mat dalam 1", "6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1", 6, 2000, "Ra8#");
        best("mat dalam 2", "r2qkb1r/pp2nppp/3p4/2pNN1B1/2BnP3/3P4/PPP2PPP/R2bK2R w KQkq - 1 1", 7, 6000, "Nf6+");
        best("menteri gratis", "rnb1kbnr/pppp1ppp/8/4p3/4P2q/5N2/PPPP1PPP/RNBQKB1R w KQkq - 0 1", 5, 3000, "Nxh4");
        if (fails > 0) { System.out.println(fails + " uji gagal"); System.exit(1); }
        System.out.println("Semua uji lulus");
    }
}
