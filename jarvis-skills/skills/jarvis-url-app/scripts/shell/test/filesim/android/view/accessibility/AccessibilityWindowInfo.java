package android.view.accessibility;
public final class AccessibilityWindowInfo { public static final int TYPE_APPLICATION=1; public AccessibilityNodeInfo r; public boolean act; public int getType(){return 1;} public AccessibilityNodeInfo getRoot(){return r;} public boolean isActive(){return act;} public boolean isFocused(){return act;} }
