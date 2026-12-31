package com.atlascompany.aura;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What was typed in the search box. Every word has to fit: part of the name, a date
 * (today, yesterday, 2024, 2024-03, 15/03/2024) or a size (&gt;10mb, &lt;500kb).
 */
final class Query {
    private static final class Word {
        String text;
        long from, to, over = -1, under = -1;
    }

    private static final Pattern YEAR = Pattern.compile("(19|20)\\d\\d");
    private static final Pattern YMD = Pattern.compile("((?:19|20)\\d\\d)[-/](\\d{1,2})(?:[-/](\\d{1,2}))?");
    private static final Pattern DMY = Pattern.compile("(?:(\\d{1,2})[-/])?(\\d{1,2})[-/]((?:19|20)\\d\\d)");
    private static final Pattern SIZE = Pattern.compile("([<>])(\\d+(?:[.,]\\d+)?)(kb|mb|gb|b)?");

    private final List<Word> words = new ArrayList<>();

    Query(String typed, long now) {
        for (String raw : typed.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
            if (raw.isEmpty()) continue;
            Word w = new Word();
            w.text = raw.startsWith("*.") ? raw.substring(1) : raw;
            Matcher m;
            if ((m = SIZE.matcher(raw)).matches()) {
                String unit = m.group(3) == null ? "mb" : m.group(3);
                double factor = unit.equals("gb") ? 1L << 30 : unit.equals("mb") ? 1L << 20 : unit.equals("kb") ? 1024 : 1;
                long bytes = (long) (Double.parseDouble(m.group(2).replace(',', '.')) * factor);
                if (m.group(1).equals(">")) w.over = bytes;
                else w.under = bytes;
                w.text = null;
            } else if (raw.equals("today") || raw.equals("hoy")) {
                days(w, now, 0, 1);
                w.text = null;
            } else if (raw.equals("yesterday") || raw.equals("ayer")) {
                days(w, now, -1, 1);
                w.text = null;
            } else if (YEAR.matcher(raw).matches()) {
                range(w, Integer.parseInt(raw), 0, 0);
            } else if ((m = YMD.matcher(raw)).matches()) {
                range(w, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), m.group(3) == null ? 0 : Integer.parseInt(m.group(3)));
            } else if ((m = DMY.matcher(raw)).matches()) {
                range(w, Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)), m.group(1) == null ? 0 : Integer.parseInt(m.group(1)));
            }
            words.add(w);
        }
    }

    boolean isEmpty() { return words.isEmpty(); }

    /** The start of the day that lies this many days from now. */
    static long midnight(long now, int shift) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_MONTH, shift);
        return c.getTimeInMillis();
    }

    private static void days(Word w, long now, int shift, int length) {
        w.from = midnight(now, shift);
        w.to = midnight(now, shift + length);
    }

    private static void range(Word w, int year, int month, int day) {
        if (month > 12 || day > 31) return;
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(year, month == 0 ? 0 : month - 1, day == 0 ? 1 : day);
        w.from = c.getTimeInMillis();
        c.add(month == 0 ? Calendar.YEAR : day == 0 ? Calendar.MONTH : Calendar.DAY_OF_MONTH, 1);
        w.to = c.getTimeInMillis();
    }

    /** size is -1 for folders, which never match a size. */
    boolean matches(String name, long size, long modified) { return matches(name, size, modified, null); }

    /** The first plain word typed, to show where it was found; null when there are only dates and sizes. */
    String word() {
        for (Word w : words) if (w.text != null && w.to == 0) return w.text;
        return null;
    }

    /** Would fit if its contents held the words: the dates and sizes already do. */
    boolean couldMatch(long size, long modified) {
        for (Word w : words) {
            if (w.over >= 0 && size <= w.over) return false;
            if (w.under >= 0 && (size < 0 || size >= w.under)) return false;
        }
        return true;
    }

    /** body is what the file says, in lower case, or null to look at the name alone. */
    boolean matches(String name, long size, long modified, String body) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (Word w : words) {
            if (w.over >= 0) {
                if (size <= w.over) return false;
            } else if (w.under >= 0) {
                if (size < 0 || size >= w.under) return false;
            } else if (w.text != null && (lower.contains(w.text) || body != null && body.contains(w.text))) {
                continue;
            } else if (w.to == 0 || modified < w.from || modified >= w.to) {
                return false;
            }
        }
        return true;
    }
}
