package android.widget;
public class TextView extends android.view.View { public CharSequence text = "";
    public TextView(android.content.Context c) { super(c); }
    public final void setText(CharSequence s) { text = s == null ? "" : s.toString(); } public CharSequence getText() { return text; }
    public void setTextSize(float f) { } public void setTypeface(android.graphics.Typeface t) { } public void setTextColor(int c) { } public int maxLines; public void setMaxLines(int n) { maxLines = n; } public void setGravity(int g) { }
    public final void setMovementMethod(android.text.method.MovementMethod m) { } }
