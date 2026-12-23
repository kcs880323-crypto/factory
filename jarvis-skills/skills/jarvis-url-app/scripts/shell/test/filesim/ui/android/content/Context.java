package android.content;
// 말풍선·카드까지 도는 시험(sim.UiMain)에서만 쓰는 흉내. 다른 시험은 android.jar 의 것을 그대로 쓴다.
public abstract class Context {
    public static final String POWER_SERVICE = "power", KEYGUARD_SERVICE = "keyguard", WINDOW_SERVICE = "window";
    public Object getSystemService(String n) { return n.equals("power") ? new android.os.PowerManager() : n.equals("keyguard") ? new android.app.KeyguardManager() : null; }
    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f) { sim.Ui.receivers.add(r); return null; }
    public void unregisterReceiver(BroadcastReceiver r) { sim.Ui.receivers.remove(r); }
    public abstract android.content.res.Resources getResources();
    public abstract android.content.pm.PackageManager getPackageManager();
    public abstract String getPackageName();
    public abstract java.io.File getFilesDir();
    public abstract SharedPreferences getSharedPreferences(String n, int m);
    public abstract void startActivity(Intent i);
    public Context getApplicationContext() { return this; }
}
