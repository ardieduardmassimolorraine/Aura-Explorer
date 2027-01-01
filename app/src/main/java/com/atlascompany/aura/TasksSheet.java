package com.atlascompany.aura;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.List;

/** The task list on screen: what is running, what waits and what already happened. */
final class TasksSheet {
    static void show(Activity a) {
        Sheet sheet = new Sheet(a, L.t("Tasks"));
        LinearLayout box = Ui.column(a);
        sheet.view(box);
        sheet.button(L.t("Clear finished"), false, Tasks::clearFinished)
                .button(L.t("History"), false, () -> Opener.screen(a, new android.content.Intent(a, HistoryActivity.class)))
                .button(L.t("OK"), true, null);
        sheet.show();
        Handler main = new Handler(Looper.getMainLooper());
        Runnable tick = new Runnable() {
            @Override public void run() {
                if (!sheet.dialog.isShowing()) return;
                fill(a, box);
                main.postDelayed(this, 400);
            }
        };
        tick.run();
    }

    private static void fill(Activity a, LinearLayout box) {
        box.removeAllViews();
        List<Tasks.Task> all = Tasks.list();
        if (all.isEmpty()) {
            TextView none = Ui.label(a, L.t("Nothing yet. Copies, moves and ZIPs appear here."), 14, Ui.subtext);
            none.setPadding(Ui.dp(a, 22), Ui.dp(a, 6), Ui.dp(a, 22), Ui.dp(a, 12));
            box.addView(none);
            return;
        }
        for (int i = all.size() - 1; i >= 0; i--) box.addView(row(a, all.get(i)));
    }

    private static LinearLayout row(Activity a, Tasks.Task t) {
        LinearLayout row = Ui.column(a);
        row.setBackground(Ui.round(a, Ui.raised, 0, 12));
        int p = Ui.dp(a, 12);
        row.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(Ui.dp(a, 14), Ui.dp(a, 3), Ui.dp(a, 14), Ui.dp(a, 3));
        row.setLayoutParams(lp);

        LinearLayout top = Ui.row(a);
        TextView title = Ui.medium(a, t.title, 14, Ui.text);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        String state = t.paused && !t.finished() ? L.t("Paused") : t.state == Tasks.WAITING ? L.t("Waiting") : t.state == Tasks.DONE ? "✓ " + L.t("Done")
                : t.state == Tasks.FAILED ? L.t("Failed") : t.state == Tasks.CANCELLED ? L.t("Cancelled")
                : t.percent() < 0 ? "…" : t.percent() + "%";
        int color = t.state == Tasks.FAILED ? 0xFFE5707B : t.state == Tasks.DONE ? Ui.kindColor(Ui.IMAGE) : Ui.accent;
        top.addView(Ui.medium(a, state, 13, color));
        row.addView(top);
        String below = t.state == Tasks.FAILED ? L.t(t.error) : t.state == Tasks.RUNNING ? t.file : t.detail;
        if (!below.isEmpty()) row.addView(Ui.label(a, below, 12, Ui.subtext));
        if (t.state == Tasks.RUNNING) {
            ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            bar.setProgress(Math.max(0, t.percent()));
            row.addView(bar, new LinearLayout.LayoutParams(-1, -2));
            row.addView(Ui.label(a, t.amount(), 11, Ui.subtext));
        }
        if (!t.finished() || (t.state == Tasks.DONE && t.undo != null)) {
            TextView button = Ui.medium(a, L.t(t.finished() ? "Undo" : "Cancel"), 13, Ui.accent);
            button.setGravity(Gravity.END);
            button.setPadding(p, Ui.dp(a, 6), 0, 0);
            button.setOnClickListener(v -> {
                if (!t.finished()) t.cancel.set(true);
                else {
                    Tasks.Job undo = t.undo;
                    t.undo = null;
                    Tasks.add(a, L.t("Undo"), t.detail, undo);
                }
            });
            if (t.finished()) row.addView(button);
            else {
                TextView pause = Ui.medium(a, L.t(t.paused ? "Resume" : "Pause"), 13, Ui.accent);
                pause.setPadding(p, Ui.dp(a, 6), p, 0);
                pause.setOnClickListener(v -> Tasks.pause(t, !t.paused));
                LinearLayout actions = Ui.row(a);
                actions.setGravity(Gravity.END);
                actions.addView(pause);
                actions.addView(button);
                row.addView(actions);
            }
        }
        return row;
    }
}
