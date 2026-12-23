package android.view.accessibility;
public final class AccessibilityEvent {
    public static final int TYPE_VIEW_CLICKED = 1, TYPE_VIEW_LONG_CLICKED = 2, TYPE_WINDOW_STATE_CHANGED = 32, TYPE_NOTIFICATION_STATE_CHANGED = 64, TYPE_WINDOW_CONTENT_CHANGED = 2048;
    final int type; final String pkg; final android.os.Parcelable data;
    public AccessibilityEvent(int t, String p, android.os.Parcelable d) { type = t; pkg = p; data = d; }
    public int getEventType() { return type; } public CharSequence getPackageName() { return pkg; } public android.os.Parcelable getParcelableData() { return data; } public java.util.List<CharSequence> getText() { return new java.util.ArrayList<>(); }
}
