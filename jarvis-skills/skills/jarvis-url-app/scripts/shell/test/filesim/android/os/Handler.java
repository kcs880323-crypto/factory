package android.os;
public class Handler { public interface Callback { boolean handleMessage(Message m); } public Handler(){} public Handler(Looper l){}
public final boolean post(Runnable r){ try { r.run(); } catch (Throwable t) { } return true; } public final boolean postDelayed(Runnable r,long ms){ return true; } public final void removeCallbacks(Runnable r){} public final void removeCallbacksAndMessages(Object o){} }
