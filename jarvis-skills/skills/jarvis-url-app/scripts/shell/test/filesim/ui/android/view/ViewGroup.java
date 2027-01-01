package android.view;
import java.util.*;
public abstract class ViewGroup extends View {
    public static class LayoutParams { public static final int MATCH_PARENT = -1, WRAP_CONTENT = -2; public int width, height; public LayoutParams(int w, int h) { width = w; height = h; } }
    public static class MarginLayoutParams extends LayoutParams { public int leftMargin, topMargin, rightMargin, bottomMargin; public MarginLayoutParams(int w, int h) { super(w, h); } public void setMargins(int a, int b, int c, int d) { } public void setMarginEnd(int e) { } }
    public final List<View> kids = new ArrayList<>();
    public ViewGroup(android.content.Context c) { super(c); }
    public void addView(View v) { kids.add(v); v.parent = this; } public void addView(View v, LayoutParams p) { addView(v); } public void addView(View v, int i) { kids.add(i, v); v.parent = this; }
    public void removeAllViews() { kids.clear(); } public int getChildCount() { return kids.size(); } public View getChildAt(int i) { return kids.get(i); }
}
