package com.orbit.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.core.app.RemoteInput;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

public class OrbitNotificationReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String token = intent.getStringExtra("token"), event = intent.getStringExtra("event"), action = intent.getStringExtra("action");
        if (token == null || event == null || !("read".equals(action) || "reply".equals(action))) return;
        Bundle result = RemoteInput.getResultsFromIntent(intent);
        CharSequence value = result == null ? null : result.getCharSequence("orbit_reply");
        String text = value == null ? "" : value.toString().trim();
        if ("reply".equals(action) && text.isEmpty()) return;
        // WorkManager has a 10KB input limit. Notification replies are intentionally short.
        if (text.length() > 1000) text = text.substring(0, 1000);
        Data data = new Data.Builder().putString("token", token).putString("event", event).putString("action", action).putString("text", text)
            .putString("title", intent.getStringExtra("title")).putString("body", intent.getStringExtra("body")).build();
        OneTimeWorkRequest work = new OneTimeWorkRequest.Builder(OrbitNotificationWorker.class).setInputData(data)
            .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build();
        WorkManager.getInstance(context).enqueueUniqueWork("orbit-" + event + "-" + action, ExistingWorkPolicy.KEEP, work);
    }
}
