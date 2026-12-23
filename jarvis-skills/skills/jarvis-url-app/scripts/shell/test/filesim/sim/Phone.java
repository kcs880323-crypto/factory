package sim;
import android.view.accessibility.*; import java.util.*;
/** 가짜 폰: 앞에 있는 앱 하나. */
public abstract interface Phone { Phone[] NOW=new Phone[1]; AccessibilityNodeInfo root(); List<AccessibilityWindowInfo> windows(); boolean global(int a); void finger(float x0,float y0,float x1,float y1,long ms); default void open(android.content.Intent i){} /** 1.37 화면 읽기의 보관분을 비움 */ default void fresh(){} /** 맨 위 창이 비어 읽혀도 붙잡아 둔 칸은 살아 있을 때 그 진짜 화면 */ default AccessibilityNodeInfo truth(){ return root(); } 
  /** AccessibilityService 가 부르는 것 (지금 폰으로 넘긴다). */
  Phone now=new Phone(){ public AccessibilityNodeInfo root(){return NOW[0].root();} public List<AccessibilityWindowInfo> windows(){return NOW[0].windows();} public boolean global(int a){return NOW[0].global(a);} public void finger(float x0,float y0,float x1,float y1,long ms){NOW[0].finger(x0,y0,x1,y1,ms);} public void open(android.content.Intent i){NOW[0].open(i);} public void fresh(){NOW[0].fresh();} public AccessibilityNodeInfo truth(){return NOW[0].truth();} }; }
