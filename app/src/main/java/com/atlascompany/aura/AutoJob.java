package com.atlascompany.aura;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Runs the automatic rules while the app is closed. */
public class AutoJob extends JobService {
    @Override public boolean onStartJob(JobParameters params) {
        L.load(this);
        new Thread(() -> {
            Automations.runAutomatic(getApplicationContext());
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) { return true; }
}
