package android.app;
public final class PendingIntent { public final String name; public PendingIntent(String n) { name = n; } public void send() { sim.Ui.opened.add(name); }
    public void send(android.content.Context c, int code, android.content.Intent i, Object f, android.os.Handler h, String p, android.os.Bundle b) { send(); } }
