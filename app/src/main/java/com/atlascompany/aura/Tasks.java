package com.atlascompany.aura;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** The list of jobs: copies, moves, deletes, ZIPs. They run one after another, also with the screen off. */
final class Tasks {
    interface Job { void run(AtomicBoolean cancel, FileOps.Progress p) throws Exception; }

    static final int WAITING = 0, RUNNING = 1, DONE = 2, FAILED = 3, CANCELLED = 4;

    static final class Task {
        final String title, detail;
        final AtomicBoolean cancel = new AtomicBoolean();
        private final AtomicLong total = new AtomicLong(), done = new AtomicLong();
        volatile int state = WAITING;
        volatile String file = "", error = "";
        /** Held back by the person; the work waits where it is. */
        volatile boolean paused;
        /** The folder the files ended up in and their names, to point them out afterwards. */
        File where;
        List<String> names;
        /** Set when the job can be taken back. */
        Job undo;
        /** True once the person has been told how it ended. */
        boolean told;
        private final Job job;

        private Task(String title, String detail, Job job) {
            this.title = title; this.detail = detail; this.job = job;
        }

        boolean finished() { return state >= DONE; }

        /** 0 to 100, or -1 while the size is unknown. */
        int percent() {
            long t = total.get();
            return t <= 0 ? -1 : (int) (Math.min(done.get(), t) * 100 / t);
        }

        String amount() {
            long t = total.get();
            return t <= 0 ? "" : Ui.size(Math.min(done.get(), t)) + " / " + Ui.size(t);
        }
    }

    private static final List<Task> ALL = new ArrayList<>();
    private static final List<Runnable> WATCHERS = new CopyOnWriteArrayList<>();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile Context app;

    static Task add(Context c, String title, String detail, Job job) {
        app = c.getApplicationContext();
        Task t = new Task(title, detail, job);
        synchronized (ALL) {
            ALL.add(t);
            while (ALL.size() > 60 && ALL.get(0).finished()) ALL.remove(0);
        }
        TaskService.start(c.getApplicationContext());
        WORKER.execute(() -> run(t));
        tell();
        return t;
    }

    /** Lists something that was already done, such as a rename, so it can be seen and undone. */
    static void record(String title, String detail, Job undo) {
        Task t = new Task(title, detail, null);
        t.state = DONE;
        t.undo = undo;
        remember(t);
        synchronized (ALL) {
            ALL.add(t);
        }
        tell();
    }

    private static void run(Task t) {
        hold(t);
        if (t.cancel.get()) t.state = CANCELLED;
        else {
            t.state = RUNNING;
            tell();
            try {
                t.job.run(t.cancel, new FileOps.Progress() {
                    @Override public void on(String n) { t.file = n; hold(t); }
                    @Override public void total(long bytes) { t.total.set(bytes); t.done.set(0); }
                    @Override public void add(long bytes) { t.done.addAndGet(bytes); hold(t); }
                });
                t.state = DONE;
            } catch (Throwable e) {
                t.state = t.cancel.get() ? CANCELLED : FAILED;
                t.error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
        }
        remember(t);
        tell();
    }

    private static void hold(Task t) {
        while (t.paused && !t.cancel.get()) android.os.SystemClock.sleep(100);
    }

    static void pause(Task t, boolean on) {
        t.paused = on;
        tell();
    }

    private static void remember(Task t) {
        if (app != null) History.add(app, t.title, t.detail,
                t.state == DONE ? "" : t.state == CANCELLED ? L.t("Cancelled") : L.t(t.error));
    }

    /** Newest last. */
    static List<Task> list() {
        synchronized (ALL) {
            return new ArrayList<>(ALL);
        }
    }

    static boolean busy() {
        for (Task t : list()) if (!t.finished()) return true;
        return false;
    }

    /** The one being worked on, or the next one. */
    static Task current() {
        for (Task t : list()) if (!t.finished()) return t;
        return null;
    }

    static int waiting() {
        int n = 0;
        for (Task t : list()) if (t.state == WAITING) n++;
        return n;
    }

    static void clearFinished() {
        synchronized (ALL) {
            ALL.removeIf(Task::finished);
        }
        tell();
    }

    static void watch(Runnable r) { WATCHERS.add(r); }

    static void unwatch(Runnable r) { WATCHERS.remove(r); }

    private static void tell() {
        MAIN.post(() -> { for (Runnable r : WATCHERS) r.run(); });
    }
}
