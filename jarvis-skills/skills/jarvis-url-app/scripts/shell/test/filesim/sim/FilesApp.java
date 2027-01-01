package sim;
import android.graphics.Rect; import android.view.accessibility.*; import java.util.*;
/** 가짜 삼성 '내 파일': 찰스님 기록(1.32, 07:58)에서 읽힌 모양 그대로. */
public class FilesApp implements Phone {
  public final List<String> files=new ArrayList<>(), trash=new ArrayList<>(), events=new ArrayList<>(); public final Set<String> on=new LinkedHashSet<>();
  boolean sel, menu, ask, left; int off; long menuAt; int taps, menus, backs, opened, wrongMenuDel; String menuFile="";
  // 설정
  public int lateMenu=1200, menuEvery=0; public boolean fingerWorks=false, backEndsSelect=false, bare=true, menuOnly=false, countText=true, menuAlways=true; public Set<String> extraOn=new HashSet<>();
  public boolean head=false, frozen=false; int exp=0; static final int HX=693; public int skipped; // head 큰 제목 줄 · frozen 위로는 어떤 방법으로도 안 넘어감(폴더를 다시 열면 맨 위)
  static final int W=1248,H=1972,T=270,B=1972,ROW=231;
  int max(){ return Math.max(0, files.size()*ROW-(B-T)+(sel?200:0)); }
  synchronized boolean outer(int a){ tick(); if(menu||ask||left) return false; int o=exp; exp=a==4096?0:HX; return o!=exp; }
  void tick(){ if(menuAt>0&&System.currentTimeMillis()>=menuAt){ menuAt=0; if(!ask&&!left){ menu=true; menus++; } } }
  AccessibilityNodeInfo n(String t,String d,int l,int tp,int r,int b){ AccessibilityNodeInfo x=new AccessibilityNodeInfo(); x.text=t; x.desc=d; x.b.set(l,tp,r,b); return x; }
  synchronized AccessibilityNodeInfo build(){ tick(); AccessibilityNodeInfo root=n(null,null,0,0,W,H); root.cls="android.widget.FrameLayout";
    if(left){ root.add(n("내장 저장공간",null,0,300,W,400)); if(head) for(String s:new String[]{"다운로드","최근 파일","휴지통"}){ int y=s.equals("다운로드")?500:s.equals("최근 파일")?750:1000; AccessibilityNodeInfo b=n(null,null,0,y,W,y+200); b.click=true; b.on=a->{ if(a!=16) return false; events.add("엶:"+s); if(s.equals("다운로드")){ left=false; off=0; exp=0; } return true; }; b.add(n(s,null,200,y+50,700,y+150)); root.add(b);} return root; }
    if(ask){ root.add(n("파일 "+on.size()+"개를 휴지통으로 이동할까요?",null,100,1500,1100,1600)); for(String s:new String[]{"취소","휴지통으로 이동"}){ AccessibilityNodeInfo b=n(s,null,s.equals("취소")?100:650,1700,s.equals("취소")?600:1150,1800); b.click=true; b.id="android:id/button1"; b.on=a->{ if(a!=16) return false; act(s); return true;}; root.add(b);} return root; }
    if(menu){ int y=500; for(String s:new String[]{"즐겨찾기에 추가","이동","복사","공유","삭제","클립보드에 복사","상세정보","이름 변경"}){ AccessibilityNodeInfo b=n(null,null,500,y,1100,y+100); b.click=true; b.add(n(s,null,520,y,1000,y+100)); b.on=a->{ if(a!=16) return false; act("메뉴:"+s); return true;}; root.add(b); y+=100;} return root; }
    AccessibilityNodeInfo bar=root.add(n(null,null,0,60,W,T)); bar.cls="android.view.ViewGroup";
    if(sel){ if(countText) bar.add(n(bare?(on.size()==0?"항목 선택":""+on.size()):on.size()+"개 선택됨",null,200,100,500,200)); AccessibilityNodeInfo c=n("취소",null,1000,100,1200,200); c.click=true; c.on=a->{endSel();return true;}; bar.add(c);} 
    else { AccessibilityNodeInfo m=n(null,"옵션 더보기",1100,140,1210,260); m.click=true; m.on=a->true; bar.add(m); }
    AccessibilityNodeInfo mid=root.add(n(null,null,0,0,W,H)); mid.cls="android.view.ViewGroup"; if(head){ mid.scroll=true; mid.on=a->a==4096||a==8192?outer(a):false; mid.add(n("다운로드",null,60,120,600,220)); }
    AccessibilityNodeInfo list=mid.add(n(null,null,0,T,W,B)); list.cls="androidx.recyclerview.widget.RecyclerView"; list.scroll=!head; if(off<max()) list.acts.add(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD); if(off>0) list.acts.add(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    list.on=a->{ if(head||a!=4096&&a!=8192) return false; return scroll(a==4096?1500:-1500); };
    for(int i=0;i<files.size();i++){ int y=T+exp+i*ROW-off; if(y+ROW<=T+exp||y>=B) continue; String f=files.get(i); AccessibilityNodeInfo r=n(null,null,0,Math.max(T+exp,y),W,Math.min(B,y+ROW)); r.cls="android.widget.imageview"; r.click=r.lng=true; r.on=a->row(f,a);
      if(sel){ AccessibilityNodeInfo c=n(null,null,20,y+60,90,y+150); c.cls="android.widget.CheckBox"; c.checkable=true; c.checked=on.contains(f); r.add(c); r.add(n(null,"파일 열기",60,y+40,180,y+170)); }
      if(y+30>=T+exp&&y+90<=B) r.add(n(f,null,220,y+30,1000,y+90)); if(y+100>=T&&y+140<=B) r.add(n("알 수 없음",null,220,y+100,600,y+140)); if(y+150>=T&&y+200<=B){ r.add(n("11월 17일 ‎오전 11:39",null,220,y+150,700,y+200)); r.add(n("268 KB",null,1000,y+150,1200,y+200)); } list.add(r); }
    if(sel&&!on.isEmpty()){ AccessibilityNodeInfo bot=root.add(n(null,null,0,1800,W,1972)); int x=0; for(String s:new String[]{"이동","복사","공유","삭제","더보기"}){ AccessibilityNodeInfo b=n(null,s,x,1800,x+240,1972); b.id="com.sec.android.app.myfiles:id/menu_"+(s.equals("삭제")?"delete":"x"); b.click=true; b.on=a->{ if(a!=16) return false; act("줄:"+s); return true;}; bot.add(b); x+=245; } }
    return root; }
  public AccessibilityNodeInfo root(){ return build(); }
  public List<AccessibilityWindowInfo> windows(){ AccessibilityWindowInfo w=new AccessibilityWindowInfo(); w.r=build(); w.act=true; return Collections.singletonList(w); }
  void endSel(){ sel=false; on.clear(); }
  synchronized boolean scroll(int d){ tick(); if(menu||ask||left) return false; int o=Math.max(0,Math.min(max(),off+d)); boolean m=o!=off; off=o; return m; }
  void later(int ms,String f){ menuAt=System.currentTimeMillis()+ms; menuFile=f; }
  synchronized boolean row(String f,int a){ tick(); if(menu||ask||left||trash.contains(f)) return false; if(a==32){ if(menuOnly){ later(200,f); return true;} sel=true; on.add(f); on.addAll(extraOn); if(lateMenu>0) later(lateMenu,f); return true; } if(a!=16) return false;
    if(!sel){ opened++; events.add("파일 열림! "+f); return true; } if(!on.remove(f)) on.add(f); if(menuEvery>0&&++taps%menuEvery==0) later(150,f); return true; }
  synchronized void act(String s){ events.add(s); if(s.equals("취소")) ask=false; else if(s.equals("휴지통으로 이동")){ ask=false; if(on.isEmpty()&&!menuFile.isEmpty()) on.add(menuFile); trash.addAll(on); files.removeAll(on); endSel(); off=Math.min(off,max()); menuAt=0; } else if(s.equals("줄:삭제")) ask=true; else if(s.equals("메뉴:삭제")){ menu=false; if(on.size()>1) wrongMenuDel++; ask=true; } else if(s.startsWith("메뉴:")) menu=false; }
  public synchronized boolean global(int a){ tick(); if(a!=1) return true; backs++; if(menu){ menu=false; if(backEndsSelect) endSel(); } else if(ask) ask=false; else if(sel) endSel(); else { left=true; events.add("폴더 나감!"); } return true; }
  public synchronized void finger(float x0,float y0,float x1,float y1,long ms){ tick(); if(menu||ask||left) return; if(Math.abs(y1-y0)>20){ int d=(int)(y0-y1); if(!head){ scroll(d); return; }
      boolean fling=sim.Phone.TURNS[0]<3; int to=exp; if(y0<T+exp){ if(Math.abs(d)>=520) exp=d>0?0:HX; return; } // 제목 줄을 밀면 제목 줄만
      if(d>0){ int use=Math.min(exp,d); if(use>0&&use<exp&&use<520) return; exp=0; d-=use; } else if(exp<HX&&off<=-d){ exp=HX; } // 위로 밀면 제목 줄이 먼저 접힌다
      if(d<0&&frozen){ exp=HX; return; }
      if(fling&&Math.abs(d)>400) d*=2.1; scroll(d); return; } int i=(int)((y0-T-exp+off)/ROW); if(i<0||i>=files.size()) return; if(ms>=500){ if(fingerWorks||menuOnly) row(files.get(i),32); } else row(files.get(i),16); }
}
