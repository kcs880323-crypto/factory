package android.accessibilityservice;
import android.graphics.Path;
public final class GestureDescription { public StrokeDescription s; public static class StrokeDescription { public Path p; public long ms; public StrokeDescription(Path p,long st,long ms){this.p=p;this.ms=ms;} public StrokeDescription(Path p,long st,long ms,boolean c){this(p,st,ms);} }
public static class Builder { GestureDescription g=new GestureDescription(); public Builder addStroke(StrokeDescription s){g.s=s;return this;} public GestureDescription build(){return g;} } }
