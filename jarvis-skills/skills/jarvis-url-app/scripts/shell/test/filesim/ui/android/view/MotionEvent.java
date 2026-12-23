package android.view;
/** 누름·뗌과 화면 자리만. */
public class MotionEvent {
    public static final int ACTION_DOWN = 0, ACTION_UP = 1, ACTION_MOVE = 2, ACTION_CANCEL = 3;
    final int k; final float x, y;
    public MotionEvent(int k, float x, float y) { this.k = k; this.x = x; this.y = y; }
    public final int getActionMasked() { return k; } public final int getAction() { return k; } public final float getRawX() { return x; } public final float getRawY() { return y; }
}
