package android.accessibilityservice;
import android.view.accessibility.*; import java.util.*;
public abstract class AccessibilityService extends android.app.Service {
    /** 1.66 시험이 따로 정하지 않으면 화면은 켜져 있고 잠기지 않았다 (CoachService.away). */
    @Override public Object getSystemService(String n) { try { return super.getSystemService(n); } catch (RuntimeException e) { if ("power".equals(n) || "keyguard".equals(n) || "audio".equals(n)) return null; throw e; } }

public static abstract class GestureResultCallback { public void onCompleted(GestureDescription g){} public void onCancelled(GestureDescription g){} }
/** 1.38 화면 찍기: 0.333초 안에 또 찍으면 '너무 이름'(3), 캡처가 막힌 화면은 창만 찍을 때 6. */
public static final class ScreenshotResult { final android.hardware.HardwareBuffer b; ScreenshotResult(java.awt.image.BufferedImage i){ b=new android.hardware.HardwareBuffer(i); } public android.hardware.HardwareBuffer getHardwareBuffer(){ return b; } public android.graphics.ColorSpace getColorSpace(){ return null; } }
public interface TakeScreenshotCallback { void onSuccess(ScreenshotResult r); void onFailure(int e); }
private long shotAt; private void shoot(boolean window, java.util.concurrent.Executor x, TakeScreenshotCallback c){ new Thread(()->{ try{Thread.sleep(60);}catch(InterruptedException e){} int[] err={1}; java.awt.image.BufferedImage i=null; synchronized(this){ if(System.currentTimeMillis()-shotAt<333) err[0]=3; else { shotAt=System.currentTimeMillis(); i=sim.Phone.now.picture(window,err); } } if(i==null) x.execute(()->c.onFailure(err[0])); else { ScreenshotResult r=new ScreenshotResult(i); x.execute(()->c.onSuccess(r)); } }).start(); }
public void takeScreenshot(int d, java.util.concurrent.Executor x, TakeScreenshotCallback c){ shoot(false,x,c); }
public void takeScreenshotOfWindow(int w, java.util.concurrent.Executor x, TakeScreenshotCallback c){ shoot(true,x,c); }
public abstract void onAccessibilityEvent(AccessibilityEvent e); public abstract void onInterrupt(); protected void onServiceConnected(){} public android.os.IBinder onBind(android.content.Intent i){return null;}
public AccessibilityNodeInfo getRootInActiveWindow(){ return sim.Phone.now.root(); }
public List<AccessibilityWindowInfo> getWindows(){ return sim.Phone.now.windows(); }
public final boolean performGlobalAction(int a){ return sim.Phone.now.global(a); }
public final boolean dispatchGesture(GestureDescription g, GestureResultCallback cb, android.os.Handler h){ try{Thread.sleep(Math.min(g.s.ms,2500));}catch(InterruptedException e){} sim.Phone.TURNS[0]=g.s.p.turns; sim.Phone.now.finger(g.s.p.x0,g.s.p.y0,g.s.p.x1,g.s.p.y1,g.s.ms); cb.onCompleted(g); return true; }
public android.content.res.Resources getResources(){ return RES; } static final android.content.res.Resources RES=new android.content.res.Resources();
public void startActivity(android.content.Intent i){ sim.Phone.now.open(i); } public android.content.pm.PackageManager getPackageManager(){ return new android.content.pm.PackageManager(); }
public final AccessibilityServiceInfo getServiceInfo(){ return null; } public final void setServiceInfo(AccessibilityServiceInfo i){} public boolean clearCache(){ sim.Phone.now.fresh(); return true; }
public String getPackageName(){ return "app.jarvis.web.myjarvis.coach"; } public java.io.File getFilesDir(){ return new java.io.File(System.getProperty("simdir")); }
static final Map<String,Object> P=new HashMap<>();
public android.content.SharedPreferences getSharedPreferences(String n,int m){ return (android.content.SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(AccessibilityService.class.getClassLoader(), new Class[]{android.content.SharedPreferences.class}, (o,me,a)->{ String k=me.getName(); if(k.equals("edit")) return java.lang.reflect.Proxy.newProxyInstance(AccessibilityService.class.getClassLoader(), new Class[]{android.content.SharedPreferences.Editor.class},(o2,m2,a2)->{ if(m2.getName().startsWith("put")) P.put((String)a2[0],a2[1]); if(m2.getName().equals("remove")) P.remove((String)a2[0]); if(m2.getName().equals("commit")) return true; return m2.getName().equals("apply")?null:o2;}); if(k.startsWith("get")&&a!=null&&a.length==2) return P.getOrDefault(a[0],a[1]); if(k.equals("contains")) return P.containsKey(a[0]); return null; }); }
}
