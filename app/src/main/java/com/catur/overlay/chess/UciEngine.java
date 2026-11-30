package com.catur.overlay.chess;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pembungkus mesin UCI (mis. Stockfish) yang berjalan sebagai proses terpisah.
 * Satu analisis pada satu waktu; stop() boleh dipanggil dari thread lain.
 */
public final class UciEngine implements Analyzer {
    public volatile String name = "UCI";
    private final Process proc;
    private final BufferedWriter out;
    private final BufferedReader in;
    private volatile boolean searching;
    private int currentMultiPv = -1;

    private UciEngine(Process proc) {
        this.proc = proc;
        this.out = new BufferedWriter(new OutputStreamWriter(proc.getOutputStream()));
        this.in = new BufferedReader(new InputStreamReader(proc.getInputStream()));
    }

    /** Jalankan mesin dan lakukan jabat tangan UCI. Melempar IOException bila gagal. */
    public static UciEngine start(String path, int threads, int hashMb) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(path);
        pb.redirectErrorStream(true);
        Process proc = pb.start();
        try {
            UciEngine e = new UciEngine(proc);
            e.handshake(threads, hashMb);
            return e;
        } catch (IOException ex) {
            proc.destroy();
            throw ex;
        }
    }

    private void handshake(int threads, int hashMb) throws IOException {
        send("uci");
        String line;
        boolean ok = false;
        while ((line = in.readLine()) != null) {
            if (line.startsWith("id name ")) name = line.substring(8).trim();
            if (line.equals("uciok")) { ok = true; break; }
        }
        if (!ok) throw new IOException("mesin tidak membalas uciok");
        send("setoption name Threads value " + Math.max(1, threads));
        send("setoption name Hash value " + Math.max(1, hashMb));
        send("isready");
        while ((line = in.readLine()) != null) {
            if (line.equals("readyok")) return;
        }
        throw new IOException("mesin berhenti saat isready");
    }

    private synchronized void send(String cmd) throws IOException {
        out.write(cmd);
        out.write('\n');
        out.flush();
    }

    @Override
    public void stop() {
        if (!searching) return;
        try { send("stop"); } catch (IOException ignored) { }
    }

    public void close() {
        try { send("quit"); } catch (IOException ignored) { }
        proc.destroy();
    }

    public boolean isAlive() {
        try { proc.exitValue(); return false; } catch (IllegalThreadStateException e) { return true; }
    }

    @Override
    public Engine.Result analyze(Position p, int maxDepth, long ms, int multiPv) {
        long t0 = System.currentTimeMillis();
        Engine.Result res = new Engine.Result();
        if (multiPv < 1) multiPv = 1;
        Map<Integer, Engine.Line> byPv = new TreeMap<>();
        int depth = 0;
        long nodes = 0;
        try {
            if (multiPv != currentMultiPv) {
                send("setoption name MultiPV value " + multiPv);
                currentMultiPv = multiPv;
            }
            send("position fen " + p.toFen());
            searching = true;
            send("go movetime " + Math.max(50, ms));
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("bestmove")) break;
                if (!line.startsWith("info ") || !line.contains(" pv ")) continue;
                String[] t = line.split("\\s+");
                int mpv = 1, d = 0, cp = 0;
                boolean hasScore = false, bound = false;
                long n = 0;
                List<String> pvTokens = new ArrayList<>();
                for (int i = 1; i < t.length; i++) {
                    String k = t[i];
                    if (k.equals("depth") && i + 1 < t.length) d = parseInt(t[++i], d);
                    else if (k.equals("multipv") && i + 1 < t.length) mpv = parseInt(t[++i], 1);
                    else if (k.equals("nodes") && i + 1 < t.length) n = parseLong(t[++i], n);
                    else if (k.equals("score") && i + 2 < t.length) {
                        String kind = t[++i];
                        int v = parseInt(t[++i], 0);
                        if (kind.equals("cp")) cp = v;
                        else if (kind.equals("mate")) {
                            int moves = Math.abs(v);
                            int mag = Engine.MATE - (2 * moves - 1);
                            cp = v > 0 ? mag : -(Engine.MATE - 2 * moves);
                        }
                        hasScore = true;
                    } else if (k.equals("lowerbound") || k.equals("upperbound")) bound = true;
                    else if (k.equals("pv")) {
                        for (int j = i + 1; j < t.length; j++) pvTokens.add(t[j]);
                        break;
                    }
                }
                if (!hasScore || bound || pvTokens.isEmpty()) continue;
                Engine.Line l = new Engine.Line();
                l.score = cp;
                Position q = p;
                for (String tok : pvTokens) {
                    int m = q.parseUci(tok);
                    if (m < 0) break;
                    l.pv.add(m);
                    q = q.play(m);
                }
                if (l.pv.isEmpty()) continue;
                l.move = l.pv.get(0);
                byPv.put(mpv, l);
                if (d > depth) depth = d;
                if (n > nodes) nodes = n;
            }
        } catch (IOException e) {
            // mesin mati: kembalikan apa yang sudah ada
        } finally {
            searching = false;
        }
        res.lines.addAll(byPv.values());
        res.depth = depth;
        res.nodes = nodes;
        res.millis = System.currentTimeMillis() - t0;
        return res;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return def; }
    }

    private static long parseLong(String s, long def) {
        try { return Long.parseLong(s); } catch (NumberFormatException e) { return def; }
    }
}
