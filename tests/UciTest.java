import com.catur.overlay.chess.*;

/** Uji pembungkus UCI dengan mesin UCI sungguhan: java UciTest /path/ke/stockfish */
public class UciTest {
    static int fails = 0;
    static void check(String name, boolean ok, String detail) {
        if (!ok) fails++;
        System.out.println((ok ? "OK   " : "FAIL ") + name + " " + detail);
    }
    public static void main(String[] a) throws Exception {
        UciEngine e = UciEngine.start(a[0], 2, 32);
        System.out.println("Mesin: " + e.name);
        Position p = Position.fromFen("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1");
        Engine.Result r = e.analyze(p, 0, 500, 3);
        check("mat dalam 1", p.san(r.best().move).equals("Ra8#"), p.san(r.best().move) + " " + Engine.scoreText(r.best().score, p.side));
        Position q = Position.fromFen("rnb1kbnr/pppp1ppp/8/4p3/4P2q/5N2/PPPP1PPP/RNBQKB1R w KQkq - 0 1");
        r = e.analyze(q, 0, 1000, 3);
        check("menteri gratis", q.san(r.best().move).equals("Nxh4"), q.san(r.best().move) + " multipv=" + r.lines.size() + " depth=" + r.depth);
        Position s = Position.start();
        r = e.analyze(s, 0, 1500, 3);
        StringBuilder sb = new StringBuilder();
        for (Engine.Line l : r.lines) {
            sb.append(s.san(l.move)).append(' ').append(Engine.scoreText(l.score, s.side)).append(" | ");
        }
        check("posisi awal multipv", r.lines.size() == 3 && r.depth >= 10, sb + "d" + r.depth + " nodes=" + r.nodes);
        // stop dari thread lain
        final UciEngine fe = e;
        new Thread(() -> { try { Thread.sleep(300); } catch (Exception x) { } fe.stop(); }).start();
        long t = System.currentTimeMillis();
        r = e.analyze(s, 0, 10000, 1);
        long dt = System.currentTimeMillis() - t;
        check("stop menghentikan analisis", dt < 3000 && r.best() != null, dt + " ms");
        // setelah stop, analisis berikutnya tetap jalan
        r = e.analyze(q, 0, 300, 1);
        check("analisis setelah stop", q.san(r.best().move).equals("Nxh4"), q.san(r.best().move));
        e.close();
        if (fails > 0) { System.out.println(fails + " gagal"); System.exit(1); }
        System.out.println("Semua uji UCI lulus");
    }
}
