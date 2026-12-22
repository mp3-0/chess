package com.example.chess;

import java.util.ArrayList;
import java.util.List;

/** Правила шахмат. Клетка = rank*8+file. Белые > 0, чёрные < 0. */
public final class Board {
    public static final int P = 1, N = 2, B = 3, R = 4, Q = 5, K = 6;
    public final int[] s = new int[64];
    public boolean white = true;
    public int castle = 15, ep = -1, half = 0;

    public record Move(int from, int to) {}

    public static Board start() {
        Board b = new Board();
        int[] back = {R, N, B, Q, K, B, N, R};
        for (int f = 0; f < 8; f++) {
            b.s[f] = back[f]; b.s[8 + f] = P;
            b.s[48 + f] = -P; b.s[56 + f] = -back[f];
        }
        return b;
    }

    Board copy() {
        Board b = new Board();
        System.arraycopy(s, 0, b.s, 0, 64);
        b.white = white; b.castle = castle; b.ep = ep; b.half = half;
        return b;
    }

    private int at(int f, int r) { return f < 0 || f > 7 || r < 0 || r > 7 ? 99 : s[r * 8 + f]; }

    private static final int[][] KN = {{1,2},{2,1},{2,-1},{1,-2},{-1,-2},{-2,-1},{-2,1},{-1,2}};
    private static final int[][] DIR = {{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}};

    boolean attacked(int sq, boolean byWhite) {
        int f = sq % 8, r = sq / 8, c = byWhite ? 1 : -1;
        if (at(f - 1, r - c) == c * P || at(f + 1, r - c) == c * P) return true;
        for (int[] d : KN) if (at(f + d[0], r + d[1]) == c * N) return true;
        for (int i = 0; i < 8; i++) {
            for (int n = 1; n < 8; n++) {
                int p = at(f + DIR[i][0] * n, r + DIR[i][1] * n);
                if (p == 0) continue;
                if (p == 99) break;
                if (p == c * Q || p == c * (i < 4 ? R : B) || (n == 1 && p == c * K)) return true;
                break;
            }
        }
        return false;
    }

    public boolean inCheck() {
        for (int i = 0; i < 64; i++)
            if (s[i] == (white ? K : -K)) return attacked(i, !white);
        return false;
    }

    public List<Move> legalMoves() {
        List<Move> all = new ArrayList<>(), ok = new ArrayList<>();
        int c = white ? 1 : -1;
        for (int sq = 0; sq < 64; sq++) {
            if (s[sq] * c <= 0) continue;
            int type = Math.abs(s[sq]), f = sq % 8, r = sq / 8;
            if (type == P) {
                if (at(f, r + c) == 0) {
                    all.add(new Move(sq, sq + 8 * c));
                    if (r == (white ? 1 : 6) && at(f, r + 2 * c) == 0) all.add(new Move(sq, sq + 16 * c));
                }
                for (int df = -1; df <= 1; df += 2) {
                    int t = at(f + df, r + c);
                    if (t != 99 && (t * c < 0 || (r + c) * 8 + f + df == ep)) all.add(new Move(sq, sq + 8 * c + df));
                }
            } else if (type == N) {
                for (int[] d : KN) add(all, sq, f + d[0], r + d[1], c);
            } else {
                int lo = type == B ? 4 : 0, hi = type == R ? 4 : 8;
                for (int i = lo; i < hi; i++)
                    for (int n = 1; n < (type == K ? 2 : 8); n++)
                        if (!add(all, sq, f + DIR[i][0] * n, r + DIR[i][1] * n, c)) break;
            }
            int home = white ? 4 : 60;
            if (type == K && sq == home && !attacked(home, !white)) {
                int bit = white ? 1 : 4;
                if ((castle & bit) != 0 && s[home + 3] == c * R && s[home + 1] == 0 && s[home + 2] == 0
                        && !attacked(home + 1, !white)) all.add(new Move(home, home + 2));
                if ((castle & bit * 2) != 0 && s[home - 4] == c * R && s[home - 1] == 0 && s[home - 2] == 0
                        && s[home - 3] == 0 && !attacked(home - 1, !white)) all.add(new Move(home, home - 2));
            }
        }
        for (Move m : all) {
            Board b = copy();
            b.make(m);
            b.white = white;
            if (!b.inCheck()) ok.add(m);
        }
        return ok;
    }

    private boolean add(List<Move> out, int from, int f, int r, int c) {
        int t = at(f, r);
        if (t == 99 || t * c > 0) return false;
        out.add(new Move(from, r * 8 + f));
        return t == 0;
    }

    /** Пешка всегда превращается в ферзя. */
    public void make(Move m) {
        int p = s[m.from()], type = Math.abs(p), c = Integer.signum(p);
        half = type == P || s[m.to()] != 0 ? 0 : half + 1;
        if (type == P && m.to() == ep) s[m.to() - 8 * c] = 0;
        ep = type == P && Math.abs(m.to() - m.from()) == 16 ? (m.from() + m.to()) / 2 : -1;
        if (type == K && m.to() - m.from() == 2) { s[m.from() + 1] = s[m.from() + 3]; s[m.from() + 3] = 0; }
        if (type == K && m.from() - m.to() == 2) { s[m.from() - 1] = s[m.from() - 4]; s[m.from() - 4] = 0; }
        s[m.to()] = type == P && (m.to() / 8 == 0 || m.to() / 8 == 7) ? c * Q : p;
        s[m.from()] = 0;
        for (int sq : new int[]{m.from(), m.to()}) {
            if (sq == 4) castle &= ~3;
            if (sq == 60) castle &= ~12;
            if (sq == 7) castle &= ~1;
            if (sq == 0) castle &= ~2;
            if (sq == 63) castle &= ~4;
            if (sq == 56) castle &= ~8;
        }
        white = !white;
    }

    // ---- бот ----
    private static final int[] VALUE = {0, 100, 320, 330, 500, 900, 0};

    private int score() {
        int v = 0;
        for (int i = 0; i < 64; i++) {
            if (s[i] == 0) continue;
            int center = 6 - (int) (Math.abs(i % 8 - 3.5) + Math.abs(i / 8 - 3.5));
            int type = Math.abs(s[i]);
            v += Integer.signum(s[i]) * (VALUE[type] + (type == K ? 0 : center * 4));
        }
        return white ? v : -v;
    }

    private int search(int depth, int a, int b) {
        List<Move> moves = legalMoves();
        if (moves.isEmpty()) return inCheck() ? -100000 - depth : 0;
        if (depth == 0) return score();
        for (Move m : moves) {
            Board n = copy();
            n.make(m);
            a = Math.max(a, -n.search(depth - 1, -b, -a));
            if (a >= b) break;
        }
        return a;
    }

    public Move best() {
        Move best = null;
        int a = -1000000;
        List<Move> moves = legalMoves();
        java.util.Collections.shuffle(moves);
        for (Move m : moves) {
            Board n = copy();
            n.make(m);
            int v = -n.search(2, -1000000, -a);
            if (v > a) { a = v; best = m; }
        }
        return best;
    }
}
