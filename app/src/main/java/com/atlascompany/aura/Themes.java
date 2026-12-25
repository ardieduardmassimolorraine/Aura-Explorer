package com.atlascompany.aura;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;

import java.util.ArrayList;
import java.util.List;

/** The theme picker: one tap changes the whole app. */
final class Themes {
    static void pick(Activity a) {
        List<Sheet.Tile> tiles = new ArrayList<>();
        for (int i = 0; i < Ui.THEMES.length; i++) {
            final int index = i;
            Ui.Theme t = Ui.THEMES[i];
            GradientDrawable swatch = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{t.colors[0], t.colors[1], t.bg, t.bg});
            swatch.setShape(GradientDrawable.OVAL);
            swatch.setStroke(Ui.dp(a, index == Ui.themeIndex(a) ? 4 : 1), index == Ui.themeIndex(a) ? Ui.text : Ui.line);
            tiles.add(new Sheet.Tile(swatch, L.t(t.name), () -> {
                Ui.prefs(a).edit().putInt("theme", index).apply();
                a.recreate();
            }, null));
        }
        new Sheet(a, L.t("Theme")).tiles(tiles, 4).show();
    }
}
