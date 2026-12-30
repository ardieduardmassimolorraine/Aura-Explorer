package com.atlascompany.aura;

import android.app.Activity;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Date;
import java.util.List;

public class HistoryActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        Ui.apply(this);
        super.onCreate(state);
        show();
    }

    private void show() {
        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(Ui.bg);
        LinearLayout bar = Ui.header(this, L.t("HISTORY"));
        List<History.Line> all = History.list(this);
        if (!all.isEmpty()) bar.addView(Ui.iconButton(this, R.drawable.ic_delete, "Clear history", v ->
                new Sheet(this, L.t("Clear history?"))
                        .message(L.t("Only this list is erased. Your files are not touched."))
                        .button(L.t("Cancel"), false, null)
                        .button(L.t("Clear"), true, () -> {
                            History.clear(this);
                            show();
                        }).show()));
        page.addView(bar);
        LinearLayout list = Ui.column(this);
        int side = Ui.dp(this, 16);
        String day = "";
        for (History.Line l : all) {
            String date = DateFormat.getMediumDateFormat(this).format(new Date(l.when));
            if (!date.equals(day)) {
                day = date;
                TextView head = Ui.medium(this, date, 12.5f, Ui.accent);
                head.setPadding(side, Ui.dp(this, 14), side, Ui.dp(this, 4));
                list.addView(head);
            }
            TextView what = Ui.label(this, l.what, 14.5f, Ui.text);
            what.setPadding(side, Ui.dp(this, 7), side, 0);
            list.addView(what);
            String under = DateFormat.getTimeFormat(this).format(new Date(l.when))
                    + (l.detail.isEmpty() ? "" : "  ·  " + l.detail)
                    + (l.outcome.isEmpty() ? "" : "  ·  " + l.outcome);
            TextView more = Ui.label(this, under, 12, l.outcome.isEmpty() ? Ui.subtext : 0xFFE5707B);
            more.setPadding(side, 0, side, Ui.dp(this, 7));
            list.addView(more);
        }
        if (all.isEmpty()) {
            TextView none = Ui.label(this, L.t("Copies, moves, deletes and archives will be listed here."), 14, Ui.subtext);
            none.setPadding(side, side, side, side);
            list.addView(none);
        }
        list.addView(Ui.footer(this));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        setContentView(page);
    }
}
