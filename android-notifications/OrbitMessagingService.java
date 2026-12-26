package com.orbit.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.RemoteInput;
import com.capacitorjs.plugins.pushnotifications.MessagingService;
import com.google.firebase.messaging.RemoteMessage;
import java.util.Map;

public class OrbitMessagingService extends MessagingService {
    static final String CHANNEL = "orbit_updates";
    @Override public void onMessageReceived(RemoteMessage message) {
        if (!"chat".equals(message.getData().get("type"))) { super.onMessageReceived(message); return; }
        Map<String, String> data = message.getData();
        show(this, data.get("event_id") != null ? data.get("event_id") : message.getMessageId(), data.get("title"), data.get("body"), data.get("action_token"));
    }
    static void show(Context context, String event, String title, String body, String token) {
        if (event == null) event = "orbit-chat";
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Orbit messages", NotificationManager.IMPORTANCE_HIGH));
        Intent open = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (open == null) return;
        open.setData(Uri.parse("https://ography001.github.io/Orbit/?tab=chat"));
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, event.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_orbit).setContentTitle(title == null ? "Orbit" : title)
            .setContentText(body == null ? "A note is waiting." : body)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(tap).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE).setVisibility(NotificationCompat.VISIBILITY_PRIVATE);
        if (token != null && !token.isEmpty()) {
            builder.addAction(new NotificationCompat.Action.Builder(0, "Mark as read", action(context, event, token, "read", title, body, false)).setAuthenticationRequired(true).build());
            RemoteInput reply = new RemoteInput.Builder("orbit_reply").setLabel("Reply to this note").build();
            builder.addAction(new NotificationCompat.Action.Builder(0, "Reply", action(context, event, token, "reply", title, body, true)).addRemoteInput(reply).setAllowGeneratedReplies(false).setAuthenticationRequired(true).build());
        }
        try { manager.notify(event, 0, builder.build()); } catch (SecurityException ignored) { /* User denied notifications. */ }
    }
    static PendingIntent action(Context context, String event, String token, String action, String title, String body, boolean mutable) {
        Intent intent = new Intent(context, OrbitNotificationReceiver.class);
        intent.setAction("com.orbit.app.NOTIFICATION_" + action);
        intent.setData(Uri.parse("orbit://notification/" + Uri.encode(event) + "/" + action));
        intent.putExtra("event", event).putExtra("token", token).putExtra("action", action).putExtra("title", title).putExtra("body", body);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (mutable && Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        else if (!mutable) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, 0, intent, flags);
    }
}
