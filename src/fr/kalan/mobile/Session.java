package fr.kalan.mobile;

import android.app.*;
import android.content.*;

final class Session {
    // All state changes and UI reads run on the main looper in one app process.
    static boolean vpn, gps;
    static String network = "Déconnecté", position = "Position réelle";
    static final String CHANGE = "fr.kalan.mobile.STATE", STOP = "fr.kalan.mobile.STOP";

    static void refresh(Context c) {
        c.sendBroadcast(new Intent(CHANGE).setPackage(c.getPackageName()));
    }

    static void foreground(Service s, int id, String title, String text) {
        String channel = "sessions";
        NotificationManager manager = s.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(channel, "Sessions Kalan", NotificationManager.IMPORTANCE_LOW));
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(s, 0, new Intent(s, Dashboard.class), flags);
        PendingIntent stop = PendingIntent.getService(s, id, new Intent(s, s.getClass()).setAction(STOP), flags);
        Notification notification = new Notification.Builder(s, channel)
            .setSmallIcon(R.drawable.kalan).setContentTitle(title).setContentText(text)
            .setContentIntent(open).setOngoing(true).addAction(0, "Arrêter", stop).build();
        s.startForeground(id, notification);
    }
}
