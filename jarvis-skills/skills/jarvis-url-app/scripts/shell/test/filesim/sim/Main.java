package sim;
import app.jarvis.urlapp.*; import java.lang.reflect.*; import java.util.*; import java.util.concurrent.*;
public class Main {
  static Object fld(Object o,String n) throws Exception { Field f=CS.getDeclaredField(n); f.setAccessible(true); return f.get(o); }
  static void set(Object o,String n,Object v) throws Exception { Field f=CS.getDeclaredField(n); f.setAccessible(true); f.set(o,v); }
  static Class<?> CS;
  public static void main(String[] a) throws Exception { CS=Class.forName("app.jarvis.urlapp.CoachService"); String mode=a[0]; int total=Integer.parseInt(a[1]), nd=Integer.parseInt(a[2]);
    FilesApp f=new FilesApp(); Phone.NOW[0]=f; for(int i=0;i<total;i++) f.files.add("문서_"+i+".pdf"); List<String> del=new ArrayList<>();
    f.files.set(5,"앱-1.99.apk"); for(int i=0;i<nd;i++){ int at=mode.contains("upper")?20+i*5:i<4?total-1-i:12+(i-4)*Math.max(2,(total-30)/nd); String n="앱-1."+(98-i)+".apk"; f.files.set(at,n); del.add(n);} 
    if(mode.contains("kinds")){ f.files.set(8,"안내문.pdf"); f.files.set(9,"안내문 (1).pdf"); f.files.set(10,"영상.mp4"); f.files.set(11,"영상 (2).mp4"); } // 1.34 다른 종류의 복사본은 그대로 두어야 한다
    if(mode.contains("head")){ f.head=true; f.exp=693; } if(mode.contains("frozen")) f.frozen=true; if(mode.contains("every1")) f.menuEvery=1; if(mode.contains("every3")) f.menuEvery=3; if(mode.contains("finger")) f.fingerWorks=true; if(mode.contains("nolate")) f.lateMenu=0; if(mode.contains("backends")) f.backEndsSelect=true; if(mode.contains("full")) f.bare=false; if(mode.contains("nocount")) f.countText=false; if(mode.contains("menuonly")) f.menuOnly=true; if(mode.contains("mid")) f.lateMenu=750; if(mode.contains("every2")) f.menuEvery=2; if(mode.contains("slow")) f.lateMenu=1700; if(mode.contains("extra")) f.extraOn.add("문서_1.pdf");
    Field uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true); Object svc=((sun.misc.Unsafe)uf.get(null)).allocateInstance(CS);
    set(svc,"main",new android.os.Handler()); set(svc,"lastScroll",""); set(svc,"labels",new java.util.concurrent.ConcurrentHashMap<String,String>());
    Constructor<?> cc=Class.forName("app.jarvis.urlapp.CoachPolicy$Command").getDeclaredConstructor(); cc.setAccessible(true); Object cmd=cc.newInstance();
    Field x=cmd.getClass().getDeclaredField("fileOld"); x.setAccessible(true); x.set(cmd,true); x=cmd.getClass().getDeclaredField("fileCopies"); x.setAccessible(true); x.set(cmd,true);
    if(mode.contains("kinds")){ x=cmd.getClass().getDeclaredField("fileSaid"); x.setAccessible(true); x.set(cmd,"중복된 apk파일 삭제"); }
    Thread yes=new Thread(()->{ try { while(true){ Object q=fld(svc,"confirmQ"); if(q!=null) ((ArrayBlockingQueue<Boolean>)q).offer(true); Thread.sleep(50);} } catch(Exception e){} }); yes.setDaemon(true); yes.start();
    Method m=CS.getDeclaredMethod("fileCleanup",cmd.getClass()); m.setAccessible(true); long t0=System.currentTimeMillis(); String r; try { r=(String)m.invoke(svc,cmd); } catch(InvocationTargetException e){ e.getCause().printStackTrace(); r="예외 "+e.getCause(); }
    boolean clean=new HashSet<>(f.trash).equals(new HashSet<>(del)); boolean wrong=!del.containsAll(f.trash);
    System.out.println((clean?"[끝까지] ":wrong?"[잘못 지움!] ":"[일부] ")+mode+" · 휴지통 "+f.trash.size()+"/"+del.size()+" · 메뉴 "+f.menus+" · 연 파일 "+f.opened+" · 폴더 나감 "+f.left+" · "+(System.currentTimeMillis()-t0)/1000+"초 · "+r+" · 덧말 "+fld(svc,"localNote"));
    if(a.length>3) { Method all=Class.forName("app.jarvis.urlapp.CoachLog").getDeclaredMethod("all",android.content.Context.class); all.setAccessible(true); for(Object s:(List<?>)all.invoke(null,svc)) System.out.println("   "+s); }
    System.exit(0); } }
