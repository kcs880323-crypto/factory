package sim;
import java.lang.reflect.*; import java.util.*; import java.util.concurrent.*;
/** 가짜 지도 앱에서 식당 예약을 CoachService 코드 그대로: BookMain <상황> <시킬 말> [이어서 할 말…] */
public class BookMain {
  static Class<?> CS; static Object fld(Object o,String n) throws Exception { Field f=o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); } static void set(Object o,String n,Object v) throws Exception { Field f=CS.getDeclaredField(n); f.setAccessible(true); f.set(o,v); }
  static Object call(Object o,Class<?> c,String n,Object... a) throws Exception { for(Method m:c.getDeclaredMethods()) if(m.getName().equals(n)&&m.getParameterCount()==a.length){ m.setAccessible(true); return m.invoke(o,a); } throw new NoSuchMethodException(n); }
  public static void main(String[] a) throws Exception { CS=Class.forName("app.jarvis.urlapp.CoachService"); String mode=a[0]; MapApp f=new MapApp(); Phone.NOW[0]=f; f.miss=mode.contains("miss"); f.none=mode.contains("none"); f.dead=mode.contains("dead"); f.half=mode.contains("half"); f.book=mode.contains("book"); f.sep=mode.contains("sep"); f.direct=mode.contains("direct"); if(mode.contains("slow")) f.openMs=4200; if(mode.contains("fast")) f.openMs=300;
    Map<String,String> ap=android.content.pm.PackageManager.APPS; ap.put("com.nhn.android.nmap","네이버지도"); if(!mode.contains("mapo")) ap.put("co.kr.catchtable.android.catchtable_app","캐치테이블"); if(mode.contains("nav")) ap.put("com.nhn.android.search","네이버");
    Field cf=Class.forName("app.jarvis.urlapp.CoachScreens").getDeclaredField("CT_PINS"); cf.setAccessible(true); f.catchScreen=(String)cf.get(null);
    Field uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true); Object svc=((sun.misc.Unsafe)uf.get(null)).allocateInstance(CS); set(svc,"main",new android.os.Handler()); set(svc,"lastScroll","");
    for(Field x:CS.getDeclaredFields()) if(!Modifier.isStatic(x.getModifiers())&&!x.getType().isPrimitive()){ x.setAccessible(true); if(x.get(svc)!=null) continue; if(x.getType()==String.class) x.set(svc,""); else if(x.getType()==ArrayDeque.class) x.set(svc,new ArrayDeque<>()); else if(x.getType()==List.class) x.set(svc,new ArrayList<>()); else if(x.getType()==Set.class) x.set(svc,new HashSet<>()); else if(x.getType()==Map.class) x.set(svc,new HashMap<>()); }
    set(svc,"localNote",null);
    Thread no=new Thread(()->{ try { while(true){ Field q=CS.getDeclaredField("confirmQ"); q.setAccessible(true); Object v=q.get(svc); if(v!=null){ f.events.add("확인 카드 → 아니요"); ((ArrayBlockingQueue<Boolean>)v).offer(false); Thread.sleep(300);} Thread.sleep(50);} } catch(Exception e){} }); no.setDaemon(true); no.start();
    Class<?> B=Class.forName("app.jarvis.urlapp.CoachBook"); long t0=System.currentTimeMillis();
    for(int k=1;k<a.length;k++){ long t=System.currentTimeMillis(); f.events.add("── 말: "+a[k]); try { if(k==1) call(svc,CS,"startBook",a[k]); else f.events.add("이어서 → "+call(svc,CS,"bookFollowUp",a[k])); } catch(InvocationTargetException e){ e.getCause().printStackTrace(); }
      String[] c=(String[])fld(svc,"pcCard"); System.out.println("["+mode+"] "+a[k]+" ("+(System.currentTimeMillis()-t)/1000+"초) → "+(c==null?"카드 없음":c[0]+" · "+c[1]+" · "+c[2].replace("\n"," / "))); }
    boolean wrong=false; for(String e:f.events) wrong|=e.startsWith("누름")&&!e.contains("문정역점"); System.out.println((wrong?"[엉뚱한 지점을 누름!] ":"[엉뚱한 지점 안 누름] ")+f.events);
    if(System.getProperty("log")!=null) for(Object s:(List<?>)call(null,Class.forName("app.jarvis.urlapp.CoachLog"),"all",svc)) System.out.println("   "+s);
    System.exit(0); } }
