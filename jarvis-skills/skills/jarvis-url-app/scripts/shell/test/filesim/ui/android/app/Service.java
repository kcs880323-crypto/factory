package android.app;
public abstract class Service extends android.content.ContextWrapper {
    public abstract android.os.IBinder onBind(android.content.Intent i);
    public void onDestroy() { }
    public boolean onUnbind(android.content.Intent i) { return false; }
}
