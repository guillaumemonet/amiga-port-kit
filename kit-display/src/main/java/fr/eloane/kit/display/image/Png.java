package fr.eloane.kit.display.image;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;

/**
 * Lecture et écriture de PNG en Java pur (sans ImageIO, donc aussi sur Android), pour les données
 * qu'un portage extrait des disquettes et relit.
 *
 * <p>Lecture : tous les types de couleur (gris, RVB, palette, gris + alpha, RVBA), profondeurs 1 à
 * 16 bits, transparence {@code tRNS}, entrelacement Adam7. Une image à palette garde ses indices
 * ({@link Picture#index}).
 *
 * <p>Écriture : RVBA (ou RVB si l'image est opaque), palette 8 bits (avec transparence), gris 8 bits.
 */
public final class Png {

    private static final byte[] SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};

    private Png() {
    }

    // ------------------------------------------------------------------ lecture

    public static Picture read(Path p) throws IOException {
        return read(Files.readAllBytes(p));
    }

    public static Picture read(InputStream in) throws IOException {
        return read(in.readAllBytes());
    }

    public static Picture read(byte[] d) throws IOException {
        for (int i = 0; i < 8; i++) {
            if (d.length < 8 || d[i] != SIGNATURE[i]) {
                throw new IOException("not a PNG file");
            }
        }
        int pos = 8;
        int w = 0, h = 0, depth = 0, type = -1, interlace = 0;
        int[] plte = null;
        byte[] trns = null;
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        while (pos + 8 <= d.length) {
            int len = be32(d, pos);
            String kind = new String(d, pos + 4, 4, StandardCharsets.ISO_8859_1);
            int data = pos + 8;
            if (len < 0 || data + len > d.length) {
                throw new IOException("truncated PNG chunk " + kind);
            }
            switch (kind) {
                case "IHDR" -> {
                    w = be32(d, data);
                    h = be32(d, data + 4);
                    depth = d[data + 8] & 0xff;
                    type = d[data + 9] & 0xff;
                    interlace = d[data + 12] & 0xff;
                }
                case "PLTE" -> {
                    plte = new int[len / 3];
                    for (int i = 0; i < plte.length; i++) {
                        plte[i] = 0xff000000 | (d[data + 3 * i] & 0xff) << 16
                                | (d[data + 3 * i + 1] & 0xff) << 8 | (d[data + 3 * i + 2] & 0xff);
                    }
                }
                case "tRNS" -> {
                    trns = new byte[len];
                    System.arraycopy(d, data, trns, 0, len);
                }
                case "IDAT" -> idat.write(d, data, len);
                default -> {
                }
            }
            pos = data + len + 4;
            if (kind.equals("IEND")) {
                break;
            }
        }
        if (w <= 0 || h <= 0 || type < 0) {
            throw new IOException("PNG without header");
        }
        int channels = switch (type) {
            case 0, 3 -> 1;
            case 2 -> 3;
            case 4 -> 2;
            case 6 -> 4;
            default -> throw new IOException("PNG colour type " + type);
        };
        if (type == 3 && plte == null) {
            throw new IOException("PNG palette missing");
        }
        byte[] raw = inflate(idat.toByteArray());
        int bitsPerPixel = channels * depth;
        int bpp = Math.max(1, bitsPerPixel / 8);
        int[] argb = new int[w * h];
        byte[] indices = type == 3 ? new byte[w * h] : null;
        Decoder dec = new Decoder(raw, type, depth, plte, trns, argb, indices, w);
        if (interlace == 0) {
            dec.pass(w, h, bitsPerPixel, bpp, 0, 0, 1, 1);
        } else {
            int[][] adam = {{0, 0, 8, 8}, {4, 0, 8, 8}, {0, 4, 4, 8}, {2, 0, 4, 4}, {0, 2, 2, 4}, {1, 0, 2, 2}, {0, 1, 1, 2}};
            for (int[] a : adam) {
                int pw = (w - a[0] + a[2] - 1) / a[2], ph = (h - a[1] + a[3] - 1) / a[3];
                if (pw > 0 && ph > 0) {
                    dec.pass(pw, ph, bitsPerPixel, bpp, a[0], a[1], a[2], a[3]);
                }
            }
        }
        if (indices != null) {
            int[] palette = plte.clone();
            if (trns != null) {
                for (int i = 0; i < Math.min(trns.length, palette.length); i++) {
                    palette[i] = (trns[i] & 0xff) << 24 | (palette[i] & 0xffffff);
                }
            }
            return Picture.indexed(w, h, indices, palette);
        }
        boolean opaque = type != 4 && type != 6 && trns == null;
        return new Picture(w, h, argb, opaque);
    }

    private static final class Decoder {
        final byte[] raw;
        final int type, depth;
        final int[] plte, argb;
        final byte[] trns, indices;
        final int width;
        int at;

        Decoder(byte[] raw, int type, int depth, int[] plte, byte[] trns, int[] argb, byte[] indices, int width) {
            this.raw = raw;
            this.type = type;
            this.depth = depth;
            this.plte = plte;
            this.trns = trns;
            this.argb = argb;
            this.indices = indices;
            this.width = width;
        }

        void pass(int w, int h, int bitsPerPixel, int bpp, int x0, int y0, int dx, int dy) throws IOException {
            int stride = (w * bitsPerPixel + 7) / 8;
            byte[] prev = new byte[stride], cur = new byte[stride];
            for (int y = 0; y < h; y++) {
                if (at + 1 + stride > raw.length) {
                    throw new IOException("PNG data truncated");
                }
                int filter = raw[at++] & 0xff;
                System.arraycopy(raw, at, cur, 0, stride);
                at += stride;
                unfilter(filter, cur, prev, bpp);
                for (int x = 0; x < w; x++) {
                    int o = (y0 + y * dy) * width + x0 + x * dx;
                    pixel(cur, x, o);
                }
                byte[] t = prev;
                prev = cur;
                cur = t;
            }
        }

        private void pixel(byte[] row, int x, int o) {
            switch (type) {
                case 3 -> {
                    int i = sample(row, x);
                    indices[o] = (byte) i;
                    int a = trns != null && i < trns.length ? trns[i] & 0xff : 255;
                    argb[o] = i < plte.length ? a << 24 | (plte[i] & 0xffffff) : 0;
                }
                case 0 -> {
                    int v = sample(row, x);
                    int g = scale(v);
                    int a = trns != null && trns.length >= 2 && v == ((trns[0] & 0xff) << 8 | (trns[1] & 0xff)) ? 0 : 255;
                    argb[o] = a << 24 | g << 16 | g << 8 | g;
                }
                case 4 -> {
                    int g = byteAt(row, x, 0, 2), a = byteAt(row, x, 1, 2);
                    argb[o] = a << 24 | g << 16 | g << 8 | g;
                }
                case 2 -> {
                    int r = byteAt(row, x, 0, 3), g = byteAt(row, x, 1, 3), b = byteAt(row, x, 2, 3);
                    int a = 255;
                    if (trns != null && trns.length >= 6) {
                        int rr = wordAt(row, x, 0, 3), gg = wordAt(row, x, 1, 3), bb = wordAt(row, x, 2, 3);
                        if (rr == ((trns[0] & 0xff) << 8 | (trns[1] & 0xff)) && gg == ((trns[2] & 0xff) << 8 | (trns[3] & 0xff))
                                && bb == ((trns[4] & 0xff) << 8 | (trns[5] & 0xff))) {
                            a = 0;
                        }
                    }
                    argb[o] = a << 24 | r << 16 | g << 8 | b;
                }
                default -> {
                    int r = byteAt(row, x, 0, 4), g = byteAt(row, x, 1, 4), b = byteAt(row, x, 2, 4), a = byteAt(row, x, 3, 4);
                    argb[o] = a << 24 | r << 16 | g << 8 | b;
                }
            }
        }

        /** Un échantillon de 1 à 16 bits (gris ou indice). */
        private int sample(byte[] row, int x) {
            if (depth == 8) {
                return row[x] & 0xff;
            }
            if (depth == 16) {
                return (row[2 * x] & 0xff) << 8 | (row[2 * x + 1] & 0xff);
            }
            int bit = x * depth;
            int b = row[bit >> 3] & 0xff;
            return b >> (8 - depth - (bit & 7)) & ((1 << depth) - 1);
        }

        private int scale(int v) {
            return switch (depth) {
                case 1 -> v * 255;
                case 2 -> v * 85;
                case 4 -> v * 17;
                case 16 -> v >> 8;
                default -> v;
            };
        }

        /** L'octet de poids fort de la composante {@code c} (8 ou 16 bits). */
        private int byteAt(byte[] row, int x, int c, int channels) {
            return depth == 16 ? row[(x * channels + c) * 2] & 0xff : row[x * channels + c] & 0xff;
        }

        private int wordAt(byte[] row, int x, int c, int channels) {
            int i = (x * channels + c) * 2;
            return depth == 16 ? (row[i] & 0xff) << 8 | (row[i + 1] & 0xff) : row[x * channels + c] & 0xff;
        }
    }

    private static void unfilter(int filter, byte[] cur, byte[] prev, int bpp) throws IOException {
        int n = cur.length;
        switch (filter) {
            case 0 -> {
            }
            case 1 -> {
                for (int i = bpp; i < n; i++) {
                    cur[i] += cur[i - bpp];
                }
            }
            case 2 -> {
                for (int i = 0; i < n; i++) {
                    cur[i] += prev[i];
                }
            }
            case 3 -> {
                for (int i = 0; i < n; i++) {
                    int left = i >= bpp ? cur[i - bpp] & 0xff : 0;
                    cur[i] += (byte) ((left + (prev[i] & 0xff)) >> 1);
                }
            }
            case 4 -> {
                for (int i = 0; i < n; i++) {
                    int a = i >= bpp ? cur[i - bpp] & 0xff : 0;
                    int b = prev[i] & 0xff;
                    int c = i >= bpp ? prev[i - bpp] & 0xff : 0;
                    int p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
                    cur[i] += (byte) (pa <= pb && pa <= pc ? a : pb <= pc ? b : c);
                }
            }
            default -> throw new IOException("PNG filter " + filter);
        }
    }

    private static byte[] inflate(byte[] z) throws IOException {
        Inflater inf = new Inflater();
        try {
            inf.setInput(z);
            ByteArrayOutputStream out = new ByteArrayOutputStream(z.length * 4);
            byte[] buf = new byte[65536];
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) {
                    break;
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new IOException("bad PNG data: " + e.getMessage(), e);
        } finally {
            inf.end();
        }
    }

    private static int be32(byte[] d, int o) {
        return (d[o] & 0xff) << 24 | (d[o + 1] & 0xff) << 16 | (d[o + 2] & 0xff) << 8 | (d[o + 3] & 0xff);
    }

    // ------------------------------------------------------------------ écriture

    /** Écrit l'image : à palette si elle en a une, sinon en RVBA 8 bits (RVB si elle est opaque). */
    public static void write(Picture img, Path p) throws IOException {
        try (OutputStream o = Files.newOutputStream(p)) {
            write(img, o);
        }
    }

    public static void write(Picture img, OutputStream out) throws IOException {
        int w = img.getWidth(), h = img.getHeight();
        if (img.indexed()) {
            writeIndexed(w, h, img.indexBytes(), img.palette(), out);
            return;
        }
        boolean rgb = img.opaque();
        int ch = rgb ? 3 : 4;
        byte[] raw = new byte[h * (1 + w * ch)];
        int[] px = img.pixels();
        int o = 0;
        for (int y = 0; y < h; y++) {
            raw[o++] = 0;
            for (int x = 0; x < w; x++) {
                int v = px[y * w + x];
                raw[o++] = (byte) (v >> 16);
                raw[o++] = (byte) (v >> 8);
                raw[o++] = (byte) v;
                if (!rgb) {
                    raw[o++] = (byte) (v >>> 24);
                }
            }
        }
        writeChunks(out, w, h, 8, rgb ? 2 : 6, null, null, raw);
    }

    /** Écrit une image à palette 8 bits ; les couleurs de la palette sont en ARGB (alpha → tRNS). */
    public static void writeIndexed(int w, int h, byte[] indices, int[] palette, OutputStream out) throws IOException {
        byte[] raw = new byte[h * (1 + w)];
        for (int y = 0; y < h; y++) {
            System.arraycopy(indices, y * w, raw, y * (1 + w) + 1, w);
        }
        byte[] plte = new byte[palette.length * 3];
        int lastAlpha = -1;
        for (int i = 0; i < palette.length; i++) {
            plte[3 * i] = (byte) (palette[i] >> 16);
            plte[3 * i + 1] = (byte) (palette[i] >> 8);
            plte[3 * i + 2] = (byte) palette[i];
            if ((palette[i] >>> 24) != 0xff) {
                lastAlpha = i;
            }
        }
        byte[] trns = null;
        if (lastAlpha >= 0) {
            trns = new byte[lastAlpha + 1];
            for (int i = 0; i <= lastAlpha; i++) {
                trns[i] = (byte) (palette[i] >>> 24);
            }
        }
        writeChunks(out, w, h, 8, 3, plte, trns, raw);
    }

    /** Écrit une image en niveaux de gris 8 bits. */
    public static void writeGray(int w, int h, byte[] gray, OutputStream out) throws IOException {
        byte[] raw = new byte[h * (1 + w)];
        for (int y = 0; y < h; y++) {
            System.arraycopy(gray, y * w, raw, y * (1 + w) + 1, w);
        }
        writeChunks(out, w, h, 8, 0, null, null, raw);
    }

    private static void writeChunks(OutputStream out, int w, int h, int depth, int type, byte[] plte, byte[] trns,
            byte[] raw) throws IOException {
        DataOutputStream o = new DataOutputStream(out);
        o.write(SIGNATURE);
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        DataOutputStream ih = new DataOutputStream(ihdr);
        ih.writeInt(w);
        ih.writeInt(h);
        ih.write(depth);
        ih.write(type);
        ih.write(0);
        ih.write(0);
        ih.write(0);
        chunk(o, "IHDR", ihdr.toByteArray());
        if (plte != null) {
            chunk(o, "PLTE", plte);
        }
        if (trns != null) {
            chunk(o, "tRNS", trns);
        }
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        Deflater def = new Deflater(Deflater.BEST_COMPRESSION);
        try (DeflaterOutputStream dz = new DeflaterOutputStream(z, def)) {
            dz.write(raw);
        } finally {
            def.end();
        }
        chunk(o, "IDAT", z.toByteArray());
        chunk(o, "IEND", new byte[0]);
        o.flush();
    }

    private static void chunk(DataOutputStream o, String kind, byte[] data) throws IOException {
        byte[] k = kind.getBytes(StandardCharsets.ISO_8859_1);
        o.writeInt(data.length);
        o.write(k);
        o.write(data);
        CRC32 crc = new CRC32();
        crc.update(k);
        crc.update(data);
        o.writeInt((int) crc.getValue());
    }
}
