package com.atlascompany.aura;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.QuoteSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.view.View;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The Markdown basics, drawn two ways: over the text while writing, and as a clean page for reading. */
final class Markdown {
    static final Pattern HEADING = Pattern.compile("^(#{1,6})[ \\t]+");
    static final Pattern QUOTE = Pattern.compile("^[ \\t]*>[ \\t]?");
    static final Pattern TASK = Pattern.compile("^([ \\t]*)[-*+] \\[([ xX])\\] ?");
    static final Pattern BULLET = Pattern.compile("^([ \\t]*)[-*+][ \\t]+");
    static final Pattern NUMBER = Pattern.compile("^([ \\t]*)(\\d{1,9})([.)])[ \\t]+");
    private static final Pattern RULE = Pattern.compile("^[ \\t]*(-{3,}|\\*{3,}|_{3,})[ \\t]*$");
    private static final Pattern INLINE = Pattern.compile(
            "`([^`\\n]+)`"
            + "|\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*"
            + "|__(?=\\S)(.+?)(?<=\\S)__"
            + "|~~(?=\\S)(.+?)(?<=\\S)~~"
            + "|\\[\\[([^\\]\\[\\n]+)\\]\\]"
            + "|\\[([^\\]\\[\\n]*)\\]\\(([^)\\s]+)\\)"
            + "|(?<![*\\w])\\*(?=[^\\s*])(.+?)(?<=[^\\s*])\\*(?![*\\w])"
            + "|(?<![\\w])_(?=[^\\s_])(.+?)(?<=[^\\s_])_(?![\\w])"
            + "|(https?://[^\\s)\\]<>]+)");

    /** Marks our own styling, so it can be taken off without touching anything else. */
    interface Md { }
    private static final class Size extends RelativeSizeSpan implements Md { Size(float s) { super(s); } }
    private static final class Face extends StyleSpan implements Md { Face(int s) { super(s); } }
    private static final class Ink extends ForegroundColorSpan implements Md { Ink(int c) { super(c); } }
    private static final class Back extends BackgroundColorSpan implements Md { Back(int c) { super(c); } }
    private static final class Strike extends StrikethroughSpan implements Md { }
    private static final class Under extends UnderlineSpan implements Md { }
    private static final class Mono extends TypefaceSpan implements Md { Mono() { super("monospace"); } }

    /** What the reading page can do when something in it is tapped. */
    interface Reader {
        void box(int at);
        void wiki(String name);
        void web(String url);
    }

    private static int faint() { return Ui.alpha(Ui.subtext, 0x99); }
    private static int codeBack() { return Ui.alpha(Ui.subtext, 0x26); }

    private static void span(Spannable s, Object what, int from, int to) {
        if (to > from) s.setSpan(what, from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static boolean fence(String line) { return line.trim().startsWith("```"); }

    /** Styles the lines touched by the range, leaving every character in place. */
    static void style(Spannable s, int from, int to) {
        String all = s.toString();
        from = Math.max(0, Math.min(from, all.length()));
        to = Math.max(from, Math.min(to, all.length()));
        from = all.lastIndexOf('\n', from - 1) + 1;
        int end = all.indexOf('\n', to);
        to = end < 0 ? all.length() : end;
        for (Md old : s.getSpans(from, to, Md.class)) s.removeSpan(old);
        boolean code = false;
        for (int at = all.indexOf("```"); at >= 0 && at < from; at = all.indexOf("```", at + 3)) {
            if (all.substring(all.lastIndexOf('\n', at) + 1, at).trim().isEmpty()) code = !code;
        }
        for (int start = from; start <= to; ) {
            int stop = all.indexOf('\n', start);
            if (stop < 0) stop = all.length();
            String line = all.substring(start, stop);
            if (fence(line)) {
                code = !code;
                span(s, new Ink(faint()), start, stop);
                span(s, new Mono(), start, stop);
            } else if (code) {
                span(s, new Mono(), start, stop);
                span(s, new Back(codeBack()), start, stop);
            } else styleLine(s, line, start);
            start = stop + 1;
        }
    }

    private static void styleLine(Spannable s, String line, int start) {
        int stop = start + line.length();
        Matcher m;
        if ((m = HEADING.matcher(line)).find()) {
            int level = m.group(1).length();
            span(s, new Size(level == 1 ? 1.55f : level == 2 ? 1.35f : level == 3 ? 1.18f : 1.05f), start, stop);
            span(s, new Face(Typeface.BOLD), start, stop);
            span(s, new Ink(faint()), start, start + m.end());
            inline(s, line.substring(m.end()), start + m.end());
            return;
        }
        if (RULE.matcher(line).find()) {
            span(s, new Ink(faint()), start, stop);
            return;
        }
        int body = 0;
        if ((m = TASK.matcher(line)).find()) {
            body = m.end();
            span(s, new Ink(Ui.accent), start, start + body);
            span(s, new Face(Typeface.BOLD), start, start + body);
            if (!m.group(2).equals(" ")) {
                span(s, new Strike(), start + body, stop);
                span(s, new Ink(Ui.subtext), start + body, stop);
            }
        } else if ((m = BULLET.matcher(line)).find() || (m = NUMBER.matcher(line)).find()) {
            body = m.end();
            span(s, new Ink(Ui.accent), start, start + body);
            span(s, new Face(Typeface.BOLD), start, start + body);
        } else if ((m = QUOTE.matcher(line)).find()) {
            body = m.end();
            span(s, new Ink(Ui.accent), start, start + body);
            span(s, new Face(Typeface.ITALIC), start + body, stop);
            span(s, new Ink(Ui.subtext), start + body, stop);
        }
        inline(s, line.substring(body), start + body);
    }

    private static void inline(Spannable s, String text, int offset) {
        Matcher m = INLINE.matcher(text);
        while (m.find()) {
            int a = offset + m.start(), b = offset + m.end();
            if (m.group(1) != null) {
                span(s, new Mono(), a, b);
                span(s, new Back(codeBack()), a, b);
                marks(s, a, a + 1, b - 1, b);
            } else if (m.group(2) != null || m.group(3) != null) {
                int g = m.group(2) != null ? 2 : 3;
                wrapped(s, m, g, offset, new Face(Typeface.BOLD), a, b);
            } else if (m.group(4) != null) {
                wrapped(s, m, 4, offset, new Strike(), a, b);
            } else if (m.group(5) != null) {
                span(s, new Ink(Ui.accent), a + 2, b - 2);
                span(s, new Under(), a + 2, b - 2);
                marks(s, a, a + 2, b - 2, b);
            } else if (m.group(6) != null) {
                span(s, new Ink(Ui.accent), a + 1, offset + m.end(6));
                span(s, new Under(), a + 1, offset + m.end(6));
                marks(s, a, a + 1, offset + m.end(6), b);
            } else if (m.group(8) != null || m.group(9) != null) {
                wrapped(s, m, m.group(8) != null ? 8 : 9, offset, new Face(Typeface.ITALIC), a, b);
            } else {
                span(s, new Ink(Ui.accent), a, b);
            }
        }
    }

    private static void wrapped(Spannable s, Matcher m, int group, int offset, Object look, int a, int b) {
        int in = offset + m.start(group), out = offset + m.end(group);
        span(s, look, in, out);
        marks(s, a, in, out, b);
        inline(s, m.group(group), in);
    }

    private static void marks(Spannable s, int a, int in, int out, int b) {
        span(s, new Ink(faint()), a, in);
        span(s, new Ink(faint()), out, b);
    }

    /** The reading page: markers gone, boxes and links that answer to a tap. */
    static SpannableStringBuilder render(Context c, String source, Reader reader) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        boolean code = false;
        int start = 0;
        while (start <= source.length()) {
            int stop = source.indexOf('\n', start);
            if (stop < 0) stop = source.length();
            String line = source.substring(start, stop);
            int from = out.length();
            Matcher m;
            if (fence(line)) {
                code = !code;
                start = stop + 1;
                continue;
            }
            if (code) {
                out.append(line);
                span(out, new Mono(), from, out.length());
                span(out, new Back(codeBack()), from, out.length());
            } else if ((m = HEADING.matcher(line)).find()) {
                int level = m.group(1).length();
                append(out, line.substring(m.end()), reader);
                span(out, new Size(level == 1 ? 1.6f : level == 2 ? 1.38f : level == 3 ? 1.2f : 1.05f), from, out.length());
                span(out, new Face(Typeface.BOLD), from, out.length());
            } else if (RULE.matcher(line).find()) {
                out.append("────────────");
                span(out, new Ink(faint()), from, out.length());
            } else if ((m = TASK.matcher(line)).find()) {
                boolean done = !m.group(2).equals(" ");
                int at = start + m.start(2);
                out.append(m.group(1)).append(done ? "☑" : "☐").append("  ");
                tap(out, from, out.length(), () -> reader.box(at), true);
                span(out, new Size(1.12f), from, out.length());
                int text = out.length();
                append(out, line.substring(m.end()), reader);
                if (done) {
                    span(out, new Strike(), text, out.length());
                    span(out, new Ink(Ui.subtext), text, out.length());
                }
            } else if ((m = BULLET.matcher(line)).find()) {
                out.append(m.group(1)).append("•  ");
                span(out, new Ink(Ui.accent), from, out.length());
                append(out, line.substring(m.end()), reader);
            } else if ((m = QUOTE.matcher(line)).find()) {
                append(out, line.substring(m.end()), reader);
                if (out.length() == from) out.append(" ");
                span(out, new QuoteSpan(Ui.accent), from, out.length());
                span(out, new Face(Typeface.ITALIC), from, out.length());
                span(out, new Ink(Ui.subtext), from, out.length());
            } else append(out, line, reader);
            if (stop >= source.length()) break;
            out.append('\n');
            start = stop + 1;
        }
        return out;
    }

    private static void append(SpannableStringBuilder out, String text, Reader reader) {
        Matcher m = INLINE.matcher(text);
        int done = 0;
        while (m.find()) {
            out.append(text, done, m.start());
            done = m.end();
            int from = out.length();
            if (m.group(1) != null) {
                out.append(m.group(1));
                span(out, new Mono(), from, out.length());
                span(out, new Back(codeBack()), from, out.length());
            } else if (m.group(2) != null || m.group(3) != null) {
                append(out, m.group(2) != null ? m.group(2) : m.group(3), reader);
                span(out, new Face(Typeface.BOLD), from, out.length());
            } else if (m.group(4) != null) {
                append(out, m.group(4), reader);
                span(out, new Strike(), from, out.length());
            } else if (m.group(5) != null) {
                String name = m.group(5);
                out.append(name);
                tap(out, from, out.length(), () -> reader.wiki(name), false);
            } else if (m.group(6) != null) {
                String url = m.group(7);
                out.append(m.group(6).isEmpty() ? url : m.group(6));
                tap(out, from, out.length(), () -> reader.web(url), false);
            } else if (m.group(8) != null || m.group(9) != null) {
                append(out, m.group(8) != null ? m.group(8) : m.group(9), reader);
                span(out, new Face(Typeface.ITALIC), from, out.length());
            } else {
                String url = m.group(10);
                out.append(url);
                tap(out, from, out.length(), () -> reader.web(url), false);
            }
        }
        out.append(text, done, text.length());
    }

    private static void tap(SpannableStringBuilder out, int from, int to, Runnable action, boolean plain) {
        span(out, new ClickableSpan() {
            @Override public void onClick(View v) { action.run(); }
            @Override public void updateDrawState(TextPaint p) {
                p.setColor(Ui.accent);
                p.setUnderlineText(!plain);
            }
        }, from, to);
    }
}
