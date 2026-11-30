#!/usr/bin/env python3
"""Mesin UCI tiruan yang meniru format keluaran Stockfish (untuk menguji pembungkus tanpa jaringan)."""
import sys, threading, time

stop = threading.Event()
cmds = []
cv = threading.Condition()

def reader():
    for line in sys.stdin:
        line = line.strip()
        if line == "stop":
            stop.set()
        with cv:
            cmds.append(line)
            cv.notify()
    with cv:
        cmds.append("quit")
        cv.notify()

threading.Thread(target=reader, daemon=True).start()

CANNED = {
    "6k1/5ppp/8/8/8/8/5PPP/R5K1": [("a1a8", "mate 1")],
    "rnb1kbnr/pppp1ppp/8/4p3/4P2q/5N2": [("f3h4", "cp 900"), ("f3e5", "cp 20"), ("b1c3", "cp 10")],
}
START = [("e2e4", "cp 30"), ("d2d4", "cp 28"), ("g1f3", "cp 24")]

def out(s):
    sys.stdout.write(s + "\n"); sys.stdout.flush()

multipv = 1
fen = ""
while True:
    with cv:
        while not cmds:
            cv.wait()
        c = cmds.pop(0)
    if c == "uci":
        out("Stockfish 99 by the Stockfish developers (see AUTHORS file)")
        out("id name Stockfish 99")
        out("option name Threads type spin default 1 min 1 max 1024")
        out("uciok")
    elif c == "isready":
        out("readyok")
    elif c.startswith("setoption name MultiPV value"):
        multipv = int(c.split()[-1])
    elif c.startswith("position fen "):
        fen = c[len("position fen "):]
    elif c.startswith("go"):
        stop.clear()
        ms = int(c.split()[2]) if "movetime" in c else 1000
        board = fen.split()[0]
        lines = START
        for k, v in CANNED.items():
            if board.startswith(k):
                lines = v
        out("info string NNUE evaluation using nn-fake.nnue")
        t0 = time.time()
        depth = 0
        while time.time() - t0 < ms / 1000.0 and not stop.is_set():
            depth += 1
            for i, (mv, sc) in enumerate(lines[:multipv]):
                if depth == 3:
                    out("info depth %d seldepth 5 multipv %d score %s lowerbound nodes 100 nps 1000 pv %s" % (depth, i + 1, sc, mv))
                out("info depth %d seldepth %d multipv %d score %s nodes %d nps 1000000 hashfull 1 tbhits 0 time %d pv %s" % (depth, depth + 2, i + 1, sc, depth * 1000, depth * 10, mv))
            time.sleep(0.05)
        out("bestmove %s" % lines[0][0])
    elif c == "quit":
        break
