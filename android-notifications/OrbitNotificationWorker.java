package com.orbit.app;

import android.app.NotificationManager;
import android.content.Context;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class OrbitNotificationWorker extends Worker {
    public OrbitNotificationWorker(Context context, WorkerParameters parameters) { super(context, parameters); }
    @Override public Result doWork() {
        String event = getInputData().getString("event"), token = getInputData().getString("token"), action = getInputData().getString("action");
        if (event == null || token == null || action == null) return Result.failure();
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL("https://orbit-doodle-chat.lovable.app/api/public/notification-action").openConnection();
            connection.setConnectTimeout(15000); connection.setReadTimeout(15000); connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false); connection.setDoOutput(true);
            connection.setRequestProperty("Authorization", "Bearer " + token); connection.setRequestProperty("Content-Type", "application/json");
            JSONObject payload = new JSONObject().put("action", action);
            if ("reply".equals(action)) payload.put("text", getInputData().getString("text"));
            try (java.io.OutputStream output = connection.getOutputStream()) { output.write(payload.toString().getBytes(StandardCharsets.UTF_8)); }
            int status = connection.getResponseCode();
            if (status >= 200 && status < 300) {
                ((NotificationManager) getApplicationContext().getSystemService(Context.NOTIFICATION_SERVICE)).cancel(event, 0);
                return Result.success();
            }
            if ((status >= 500 || status == 429) && getRunAttemptCount() < 5) return Result.retry();
        } catch (Exception ignored) {
            if (getRunAttemptCount() < 5) return Result.retry();
        } finally { if (connection != null) connection.disconnect(); }
        OrbitMessagingService.show(getApplicationContext(), event, "Orbit action not sent", "Open Orbit to read or reply. Your action could not be completed.", null);
        return Result.failure();
    }
}
