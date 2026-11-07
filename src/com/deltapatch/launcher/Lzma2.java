package com.deltapatch.launcher;

import java.io.IOException;

/**
 * Reads the LZMA secondary compression that xdelta3 puts into patches (an .xz stream whose LZMA2 data
 * continues from window to window). One instance per section type (data / instructions / addresses),
 * kept alive for the whole patch because later windows refer back to earlier data.
 * Pure Java, no libraries.
 */
final class Lzma2 {
    private byte[] hist = new byte[1 << 16];
    private int dictCap = 1 << 26;
    private int hpos;
    private long htotal;
    private boolean hfull;
    private boolean headerDone;

    private int lc, lp, pb;
    private boolean haveProps;
    private int state, rep0, rep1, rep2, rep3;

    private short[] isMatch = new short[12 << 4], isRep = new short[12], isRepG0 = new short[12],
            isRepG1 = new short[12], isRepG2 = new short[12], isRep0Long = new short[12 << 4];
    private short[] posSlot = new short[4 << 6], posSpecial = new short[115], align = new short[16];
    private short[] lenChoice = new short[2], lenLow = new short[16 << 3], lenMid = new short[16 << 3], lenHigh = new short[256];
    private short[] repChoice = new short[2], repLow = new short[16 << 3], repMid = new short[16 << 3], repHigh = new short[256];
    private short[] lit = new short[0x300];

    // range decoder, valid inside one chunk
    private byte[] in;
    private int ip, ipEnd, range, code;

    /** Decodes one section of one window. [off, off+len) holds the compressed bytes, the result has outLen bytes. */
    byte[] decode(byte[] src, int off, int len, int outLen) throws IOException {
        int p = off, end = off + len;
        if (!headerDone) {
            if (len >= 12 && (src[p] & 0xff) == 0xFD && src[p + 1] == '7' && src[p + 2] == 'z'
                    && src[p + 3] == 'X' && src[p + 4] == 'Z' && src[p + 5] == 0) {
                p += 12;                                   // stream header
                int bh = p;
                int hdrSize = ((src[p++] & 0xff) + 1) * 4; // block header
                int flags = src[p++] & 0xff;
                if ((flags & 0x40) != 0) p = skipVar(src, p);
                if ((flags & 0x80) != 0) p = skipVar(src, p);
                int filter = src[p++] & 0xff;
                int psize = src[p++] & 0xff;
                if (filter != 0x21 || psize < 1) throw new IOException("Unsupported xz filter " + filter);
                int dp = src[p] & 0xff;
                if (dp > 40) throw new IOException("Bad LZMA2 dictionary size");
                long ds = dp == 40 ? 0xFFFFFFFFL : ((2L | (dp & 1)) << (dp / 2 + 11));
                dictCap = (int) Math.min(ds, 1 << 26);
                p = bh + hdrSize;
            }
            headerDone = true;
        }
        byte[] out = new byte[outLen];
        int op = 0;
        while (op < outLen) {
            if (p >= end) throw new IOException("LZMA data ended early");
            int c = src[p++] & 0xff;
            if (c == 0) throw new IOException("LZMA stream ended early");
            if (c < 0x80) {
                if (c > 2) throw new IOException("Bad LZMA2 chunk");
                int size = (((src[p] & 0xff) << 8) | (src[p + 1] & 0xff)) + 1;
                p += 2;
                if (c == 1) resetDict();
                if (op + size > outLen) throw new IOException("LZMA chunk too big");
                for (int i = 0; i < size; i++) { byte b = src[p + i]; put(b); out[op + i] = b; }
                p += size; op += size;
                continue;
            }
            int unc = (((c & 0x1f) << 16) | ((src[p] & 0xff) << 8) | (src[p + 1] & 0xff)) + 1;
            int comp = (((src[p + 2] & 0xff) << 8) | (src[p + 3] & 0xff)) + 1;
            p += 4;
            int mode = (c >> 5) & 3;
            if (mode == 3) resetDict();
            if (mode >= 2) {
                int pr = src[p++] & 0xff;
                if (pr >= 9 * 5 * 5) throw new IOException("Bad LZMA properties");
                pb = pr / 45; pr %= 45; lp = pr / 9; lc = pr % 9;
                if (lc + lp > 4) throw new IOException("Unsupported LZMA properties");
                lit = new short[0x300 << (lc + lp)];
                haveProps = true;
            }
            if (!haveProps) throw new IOException("LZMA properties missing");
            if (mode >= 1) resetState();
            if (op + unc > outLen) throw new IOException("LZMA chunk too big");
            decodeChunk(src, p, comp, out, op, unc);
            p += comp; op += unc;
        }
        return out;
    }

    private static int skipVar(byte[] b, int p) { while ((b[p++] & 0x80) != 0) { } return p; }

    private void resetDict() { hpos = 0; htotal = 0; hfull = false; }

    private void resetState() {
        state = 0; rep0 = rep1 = rep2 = rep3 = 0;
        for (short[] a : new short[][]{isMatch, isRep, isRepG0, isRepG1, isRepG2, isRep0Long, posSlot, posSpecial, align,
                lenChoice, lenLow, lenMid, lenHigh, repChoice, repLow, repMid, repHigh, lit})
            java.util.Arrays.fill(a, (short) 1024);
    }

    private void put(byte b) {
        hist[hpos++] = b;
        htotal++;
        if (hpos == hist.length) {
            if (hist.length < dictCap) hist = java.util.Arrays.copyOf(hist, Math.min(hist.length * 2, dictCap));
            else { hpos = 0; hfull = true; }
        }
    }

    private int get(int dist1) throws IOException {
        long avail = hfull ? hist.length : hpos;
        if (dist1 > avail || dist1 <= 0) throw new IOException("Bad LZMA distance");
        int i = hpos - dist1;
        if (i < 0) i += hist.length;
        return hist[i] & 0xff;
    }

    // ---- range decoder ----
    private void norm() {
        if (Integer.compareUnsigned(range, 1 << 24) < 0) {
            range <<= 8;
            code = (code << 8) | (ip < ipEnd ? in[ip] & 0xff : 0);
            ip++;
        }
    }

    private int bit(short[] pr, int i) {
        norm();
        int p = pr[i];
        int bound = (range >>> 11) * p;
        if (Integer.compareUnsigned(code, bound) < 0) {
            range = bound;
            pr[i] = (short) (p + ((2048 - p) >>> 5));
            return 0;
        }
        range -= bound;
        code -= bound;
        pr[i] = (short) (p - (p >>> 5));
        return 1;
    }

    private int direct(int n) {
        int r = 0;
        for (int i = 0; i < n; i++) {
            norm();
            range >>>= 1;
            int b = 0;
            if (Integer.compareUnsigned(code, range) >= 0) { code -= range; b = 1; }
            r = (r << 1) | b;
        }
        return r;
    }

    private int tree(short[] pr, int base, int bits) {
        int m = 1;
        for (int i = 0; i < bits; i++) m = (m << 1) | bit(pr, base + m);
        return m - (1 << bits);
    }

    private int rtree(short[] pr, int base, int bits) {
        int m = 1, r = 0;
        for (int i = 0; i < bits; i++) {
            int b = bit(pr, base + m);
            m = (m << 1) | b;
            r |= b << i;
        }
        return r;
    }

    private int len(short[] choice, short[] low, short[] mid, short[] high, int posState) {
        if (bit(choice, 0) == 0) return tree(low, posState << 3, 3);
        if (bit(choice, 1) == 0) return 8 + tree(mid, posState << 3, 3);
        return 16 + tree(high, 0, 8);
    }

    private void decodeChunk(byte[] src, int start, int comp, byte[] out, int op, int unc) throws IOException {
        in = src; ip = start; ipEnd = start + comp;
        if (comp < 5 || src[ip] != 0) throw new IOException("Bad LZMA chunk start");
        ip++;
        code = 0;
        for (int i = 0; i < 4; i++) code = (code << 8) | (src[ip++] & 0xff);
        range = -1;
        int posMask = (1 << pb) - 1, done = 0;
        while (done < unc) {
            int posState = (int) htotal & posMask;
            if (bit(isMatch, (state << 4) + posState) == 0) {
                int prev = htotal > 0 ? get(1) : 0;
                int base = 0x300 * ((((int) htotal & ((1 << lp) - 1)) << lc) + (prev >> (8 - lc)));
                int sym = 1;
                if (state >= 7) {
                    int mb = get(rep0 + 1), offs = 0x100;
                    do {
                        mb <<= 1;
                        int mbit = mb & offs;
                        int b = bit(lit, base + offs + mbit + sym);
                        sym = (sym << 1) | b;
                        if (b == 0) offs &= ~mbit; else offs &= mbit;
                    } while (sym < 0x100);
                } else {
                    do sym = (sym << 1) | bit(lit, base + sym); while (sym < 0x100);
                }
                byte bv = (byte) sym;
                put(bv); out[op + done++] = bv;
                state = state < 4 ? 0 : state < 10 ? state - 3 : state - 6;
                continue;
            }
            int l;
            if (bit(isRep, state) == 0) {
                rep3 = rep2; rep2 = rep1; rep1 = rep0;
                l = len(lenChoice, lenLow, lenMid, lenHigh, posState);
                state = state < 7 ? 7 : 10;
                int ls = l < 4 ? l : 3;
                int slot = tree(posSlot, ls << 6, 6);
                int dist;
                if (slot < 4) dist = slot;
                else {
                    int nd = (slot >> 1) - 1;
                    dist = (2 | (slot & 1)) << nd;
                    if (slot < 14) dist += rtree(posSpecial, dist - slot - 1, nd);
                    else {
                        dist += direct(nd - 4) << 4;
                        dist += rtree(align, 0, 4);
                    }
                }
                if (dist == -1) throw new IOException("Unexpected LZMA end marker");
                rep0 = dist;
            } else {
                if (bit(isRepG0, state) == 0) {
                    if (bit(isRep0Long, (state << 4) + posState) == 0) {
                        state = state < 7 ? 9 : 11;
                        byte bv = (byte) get(rep0 + 1);
                        put(bv); out[op + done++] = bv;
                        continue;
                    }
                } else {
                    int dist;
                    if (bit(isRepG1, state) == 0) dist = rep1;
                    else {
                        if (bit(isRepG2, state) == 0) dist = rep2;
                        else { dist = rep3; rep3 = rep2; }
                        rep2 = rep1;
                    }
                    rep1 = rep0; rep0 = dist;
                }
                l = len(repChoice, repLow, repMid, repHigh, posState);
                state = state < 7 ? 8 : 11;
            }
            l += 2;
            if (done + l > unc) throw new IOException("LZMA match crosses a chunk");
            for (int i = 0; i < l; i++) {
                byte bv = (byte) get(rep0 + 1);
                put(bv); out[op + done++] = bv;
            }
        }
    }
}
