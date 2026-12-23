package android.view;
public class View {
    public static final int VISIBLE = 0, GONE = 8;
    public interface OnClickListener { void onClick(View v); }
    public interface OnTouchListener { boolean onTouch(View v, MotionEvent e); }
    public int vis; public OnClickListener click; public Object parent; public CharSequence desc = "";
    public View(android.content.Context c) { }
    public void setVisibility(int v) { vis = v; } public int getVisibility() { return vis; }
    public void setOnClickListener(OnClickListener l) { click = l; } public void setOnTouchListener(OnTouchListener l) { }
    public void setPadding(int a, int b, int c, int d) { } public void setBackground(android.graphics.drawable.Drawable d) { } public void setElevation(float f) { } public void setAlpha(float f) { alpha = f; } public float alpha = 1; public float getAlpha() { return alpha; }
    public void setContentDescription(CharSequence s) { desc = s; } public void scrollTo(int x, int y) { } public final ViewParent getParent() { return parent == null ? null : P; }
    public boolean performHapticFeedback(int k) { sim.Ui.buzz++; return true; } public void setMinimumWidth(int w) { } public void setLayoutParams(ViewGroup.LayoutParams p) { }
    static final ViewParent P = (ViewParent) java.lang.reflect.Proxy.newProxyInstance(View.class.getClassLoader(), new Class[]{ViewParent.class}, (o, m, a) -> null);
}
