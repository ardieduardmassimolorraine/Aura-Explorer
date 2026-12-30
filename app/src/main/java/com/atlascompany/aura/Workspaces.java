package com.atlascompany.aura;

import android.content.Context;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Named sets of panel folders, such as "Videos" or "Study". */
final class Workspaces {
    static final class Set {
        final String name;
        final List<String> paths;

        Set(String name, List<String> paths) {
            this.name = name;
            this.paths = paths;
        }
    }

    static List<Set> list(Context c) {
        List<Set> out = new ArrayList<>();
        for (String line : Ui.prefs(c).getString("workspaces", "").split("\n")) {
            String[] p = line.split("\t");
            if (p.length >= 3) out.add(new Set(p[0], new ArrayList<>(Arrays.asList(p).subList(1, p.length))));
        }
        return out;
    }

    private static void write(Context c, List<Set> all) {
        StringBuilder s = new StringBuilder();
        for (Set set : all) {
            s.append(set.name);
            for (String path : set.paths) s.append('\t').append(path);
            s.append('\n');
        }
        Ui.prefs(c).edit().putString("workspaces", s.toString()).apply();
    }

    /** A name already in use is replaced. */
    static void save(Context c, String name, List<String> paths) {
        String clean = name.replace('\t', ' ').replace('\n', ' ').trim();
        if (clean.isEmpty()) return;
        List<Set> all = list(c);
        all.removeIf(s -> s.name.equals(clean));
        all.add(new Set(clean, paths));
        write(c, all);
    }

    static void remove(Context c, String name) {
        List<Set> all = list(c);
        all.removeIf(s -> s.name.equals(name));
        write(c, all);
    }
}
