package com.atlascompany.aura;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/** Reads the flattened picture a PSD carries, shrunk while reading so big documents fit in memory. */
final class Psd {
    static final class Picture {
        final int width, height;
        final int[] pixels;
        Picture(int w, int h, int[] p) { width = w; height = h; pixels = p; }
    }

    static Picture read(InputStream raw, int max) throws IOException {
        DataInputStream in = new DataInputStream(raw);
        if (in.readInt() != 0x38425053 || in.readUnsignedShort() != 1) throw new IOException("Not a PSD");
        skip(in, 6);
        int channels = in.readUnsignedShort();
        int height = in.readInt(), width = in.readInt();
        int depth = in.readUnsignedShort(), mode = in.readUnsignedShort();
        if (width <= 0 || height <= 0 || width > 30000 || height > 30000 || channels < 1 || channels > 56
                || (depth != 8 && depth != 16) || (mode != 1 && mode != 3 && mode != 4))
            throw new IOException("Unsupported PSD");
        for (int i = 0; i < 3; i++) skip(in, in.readInt() & 0xFFFFFFFFL);
        int compression = in.readUnsignedShort();
        if (compression > 1) throw new IOException("Unsupported PSD");
        int[] packed = null;
        if (compression == 1) {
            packed = new int[channels * height];
            for (int i = 0; i < packed.length; i++) packed[i] = in.readUnsignedShort();
        }
        int step = Math.max(1, (Math.max(width, height) + max - 1) / max);
        int w = (width + step - 1) / step, h = (height + step - 1) / step;
        int colors = mode == 1 ? 1 : mode == 3 ? 3 : 4;
        int used = Math.min(channels, colors + 1);
        if (used < colors) throw new IOException("Unsupported PSD");
        byte[][] planes = new byte[used][w * h];
        int bytes = depth / 8, rowBytes = width * bytes;
        byte[] row = new byte[rowBytes];
        for (int c = 0; c < used; c++) {
            for (int y = 0; y < height; y++) {
                boolean wanted = y % step == 0;
                if (packed != null) {
                    int length = packed[c * height + y];
                    if (!wanted) { skip(in, length); continue; }
                    byte[] data = new byte[length];
                    in.readFully(data);
                    unpack(data, row);
                } else {
                    if (!wanted) { skip(in, rowBytes); continue; }
                    in.readFully(row);
                }
                int at = y / step * w;
                for (int x = 0; x < width; x += step) planes[c][at++] = row[x * bytes];
            }
        }
        int[] out = new int[w * h];
        for (int i = 0; i < out.length; i++) {
            int r, g, b;
            if (mode == 1) r = g = b = planes[0][i] & 255;
            else if (mode == 3) {
                r = planes[0][i] & 255;
                g = planes[1][i] & 255;
                b = planes[2][i] & 255;
            } else {
                // CMYK is stored upside down: 255 means no ink.
                int k = planes[3][i] & 255;
                r = (planes[0][i] & 255) * k / 255;
                g = (planes[1][i] & 255) * k / 255;
                b = (planes[2][i] & 255) * k / 255;
            }
            // Only an RGB or grey document's extra channel is read as see-through.
            int a = used > colors && channels == colors + 1 ? planes[colors][i] & 255 : 255;
            out[i] = a << 24 | r << 16 | g << 8 | b;
        }
        return new Picture(w, h, out);
    }

    private static void unpack(byte[] data, byte[] row) throws IOException {
        int from = 0, to = 0;
        while (from < data.length && to < row.length) {
            int n = data[from++];
            if (n >= 0) {
                int count = Math.min(n + 1, Math.min(row.length - to, data.length - from));
                System.arraycopy(data, from, row, to, count);
                from += n + 1;
                to += count;
            } else if (n != -128) {
                if (from >= data.length) throw new IOException("Damaged PSD");
                byte value = data[from++];
                for (int i = 1 - n; i > 0 && to < row.length; i--) row[to++] = value;
            }
        }
    }

    private static void skip(DataInputStream in, long n) throws IOException {
        while (n > 0) {
            long done = in.skip(n);
            if (done <= 0) {
                if (in.read() < 0) throw new EOFException();
                done = 1;
            }
            n -= done;
        }
    }
}
