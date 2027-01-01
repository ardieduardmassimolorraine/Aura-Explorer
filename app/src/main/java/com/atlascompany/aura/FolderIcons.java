package com.atlascompany.aura;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * A folder's own icon, kept inside the folder the way Windows keeps it: a desktop.ini naming an
 * icon file beside it. It travels with the folder to a USB stick, another phone or a computer.
 */
final class FolderIcons {
    static final String ICON = ".aura-icon.ico";
    static final String SETTINGS = "desktop.ini";
    private static final String SECTION = "[.ShellClassInfo]";
    private static final String OWN = "[Aura]";

    /** The picture a folder asks for, or null. */
    static File of(File dir) {
        File ini = new File(dir, SETTINGS);
        if (!ini.isFile() || ini.length() > 64 * 1024) return null;
        try {
            String name = null;
            boolean inside = false;
            for (String raw : lines(read(ini))) {
                String line = raw.trim();
                if (line.startsWith("[")) inside = line.equalsIgnoreCase(SECTION);
                else if (inside && (key(line).equals("iconresource") || key(line).equals("iconfile"))) {
                    String value = line.substring(line.indexOf('=') + 1).trim().replace("\"", "");
                    int comma = value.lastIndexOf(',');
                    if (comma > 0 && value.substring(comma + 1).trim().matches("-?\\d+")) value = value.substring(0, comma).trim();
                    // Only a picture inside the folder itself can travel with it.
                    name = value.substring(Math.max(value.lastIndexOf('\\'), value.lastIndexOf('/')) + 1);
                }
            }
            if (name == null || name.isEmpty()) return null;
            String end = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            if (!end.equals("ico") && !end.equals("png") && !end.equals("jpg") && !end.equals("jpeg") && !end.equals("bmp")) return null;
            File picture = new File(dir, name);
            return picture.isFile() ? picture : null;
        } catch (IOException unreadable) {
            return null;
        }
    }

    /** Gives the folder this picture as its icon. */
    static void set(File dir, Bitmap picture) throws IOException {
        write(new File(dir, ICON), ico(picture));
        rewrite(dir, "IconResource=" + ICON + ",0");
    }

    /** The color a folder asks for, or 0. Windows ignores these lines; Aura reads them anywhere. */
    static int color(File dir) {
        File ini = new File(dir, SETTINGS);
        if (!ini.isFile() || ini.length() > 64 * 1024) return 0;
        try {
            boolean inside = false;
            for (String raw : lines(read(ini))) {
                String line = raw.trim();
                if (line.startsWith("[")) inside = line.equalsIgnoreCase(OWN);
                else if (inside && key(line).equals("color")) {
                    String value = line.substring(line.indexOf('=') + 1).trim().replace("#", "");
                    if (value.matches("[0-9a-fA-F]{6}")) return 0xFF000000 | Integer.parseInt(value, 16);
                }
            }
        } catch (IOException unreadable) {
            // A plain folder then.
        }
        return 0;
    }

    /** A color takes the place of a picture of ours. */
    static void setColor(File dir, int color) throws IOException {
        remove(dir);
        File ini = new File(dir, SETTINGS);
        String old = ini.isFile() ? read(ini) : "";
        Charset charset = ini.isFile() ? charsetOf(ini) : StandardCharsets.ISO_8859_1;
        StringBuilder text = new StringBuilder(charset == StandardCharsets.UTF_16LE ? "\uFEFF" : "");
        for (String line : lines(old)) text.append(line).append("\r\n");
        text.append(OWN).append("\r\n").append(String.format(Locale.ROOT, "Color=#%06X", color & 0xFFFFFF)).append("\r\n");
        write(ini, text.toString().getBytes(charset));
    }

    /** Back to a plain folder. A picture the person put there themselves is left alone. */
    static void remove(File dir) throws IOException {
        rewrite(dir, null);
        File own = new File(dir, ICON);
        if (own.exists() && !own.delete()) throw new IOException("Could not remove the icon");
    }

    private static void rewrite(File dir, String icon) throws IOException {
        File ini = new File(dir, SETTINGS);
        String old = ini.isFile() ? read(ini) : "";
        Charset charset = ini.isFile() ? charsetOf(ini) : StandardCharsets.ISO_8859_1;
        List<String> out = new ArrayList<>();
        boolean inside = false, placed = false, own = false;
        for (String raw : lines(old)) {
            String line = raw.trim();
            if (line.startsWith("[")) {
                own = line.equalsIgnoreCase(OWN);
                if (own) {
                    inside = false;
                    continue;
                }
                inside = line.equalsIgnoreCase(SECTION);
                out.add(raw);
                if (inside && icon != null && !placed) {
                    out.add(icon);
                    placed = true;
                }
                continue;
            }
            String key = key(line);
            // Our own section goes with any change of icon or color.
            if (own) continue;
            if (inside && (key.equals("iconresource") || key.equals("iconfile") || key.equals("iconindex"))) continue;
            out.add(raw);
        }
        if (icon != null && !placed) {
            out.add(SECTION);
            out.add(icon);
        }
        boolean empty = true;
        for (String line : out) if (!line.trim().isEmpty() && !line.trim().equalsIgnoreCase(SECTION)) empty = false;
        if (empty) {
            if (ini.exists() && !ini.delete()) throw new IOException("Could not remove the icon");
            return;
        }
        StringBuilder text = new StringBuilder(charset == StandardCharsets.UTF_16LE ? "\uFEFF" : "");
        for (String line : out) text.append(line).append("\r\n");
        write(ini, text.toString().getBytes(charset));
    }

    private static String key(String line) {
        int equals = line.indexOf('=');
        return equals < 0 ? "" : line.substring(0, equals).trim().toLowerCase(Locale.ROOT);
    }

    private static List<String> lines(String text) {
        return text.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(text.split("\r?\n")));
    }

    /** Windows writes this file as UTF-16 or in its own single-byte letters; both are kept as they were. */
    private static Charset charsetOf(File ini) throws IOException {
        byte[] b = Files.readAllBytes(ini.toPath());
        return b.length >= 2 && b[0] == (byte) 0xFF && b[1] == (byte) 0xFE ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1;
    }

    private static String read(File ini) throws IOException {
        Charset charset = charsetOf(ini);
        String text = new String(Files.readAllBytes(ini.toPath()), charset);
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    /** Written beside and then put in place, so a half file is never left. */
    private static void write(File to, byte[] bytes) throws IOException {
        File part = new File(to.getParentFile(), "." + to.getName() + ".part");
        try {
            try (FileOutputStream out = new FileOutputStream(part)) {
                out.write(bytes);
                out.getFD().sync();
            }
            if (!part.renameTo(to)) throw new IOException("Could not save the icon");
        } finally {
            part.delete();
        }
    }

    /** A 256 pixel square with rounded corners, cut from the middle of the picture, as a Windows icon. */
    private static byte[] ico(Bitmap picture) throws IOException {
        Bitmap square = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        BitmapShader shader = new BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float scale = 256f / Math.min(picture.getWidth(), picture.getHeight());
        Matrix middle = new Matrix();
        middle.setScale(scale, scale);
        middle.postTranslate((256 - picture.getWidth() * scale) / 2f, (256 - picture.getHeight() * scale) / 2f);
        shader.setLocalMatrix(middle);
        paint.setShader(shader);
        new Canvas(square).drawRoundRect(new RectF(0, 0, 256, 256), 44, 44, paint);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        if (!square.compress(Bitmap.CompressFormat.PNG, 100, png)) throw new IOException("Could not save the icon");
        // One picture of 256 pixels (written as 0), 32 bits, stored as PNG right after the 22 byte header.
        ByteBuffer head = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
        head.putShort((short) 0).putShort((short) 1).putShort((short) 1);
        head.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0).putShort((short) 1).putShort((short) 32);
        head.putInt(png.size()).putInt(22);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        all.write(head.array());
        png.writeTo(all);
        return all.toByteArray();
    }

    /** The icon ready to draw, small enough for a tile. */
    static Bitmap load(File icon) {
        BitmapFactory.Options size = new BitmapFactory.Options();
        size.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(icon.getPath(), size);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 1;
        while (Math.max(size.outWidth, size.outHeight) / o.inSampleSize > 512) o.inSampleSize *= 2;
        return BitmapFactory.decodeFile(icon.getPath(), o);
    }
}
