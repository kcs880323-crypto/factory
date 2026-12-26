package android.graphics;
import java.awt.image.BufferedImage; import java.util.*;
/** 가짜 그림 (1.38): 그래픽 메모리의 그림(HARDWARE)은 바로 그리거나 읽으면 진짜 폰처럼 오류. 만든 그림이 모두 버려졌는지 live 로 센다. */
public final class Bitmap { public enum Config { ARGB_8888, HARDWARE } public enum CompressFormat { JPEG } public static final Set<Bitmap> live = Collections.synchronizedSet(new HashSet<>());
public final BufferedImage im; final boolean hard; boolean dead; Bitmap(BufferedImage i, boolean h){ im=i; hard=h; live.add(this); }
void soft(){ if(dead) throw new IllegalStateException("recycled"); if(hard) throw new IllegalArgumentException("Software rendering doesn't support hardware bitmaps"); }
public static Bitmap wrapHardwareBuffer(android.hardware.HardwareBuffer b, ColorSpace c){ if(b.closed) throw new IllegalStateException("closed"); return new Bitmap(b.im, true); }
public Bitmap copy(Config c, boolean m){ BufferedImage o=new BufferedImage(im.getWidth(), im.getHeight(), BufferedImage.TYPE_INT_RGB); o.createGraphics().drawImage(im,0,0,null); return new Bitmap(o,false); }
public static Bitmap createBitmap(int w, int h, Config c){ return new Bitmap(new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB), false); }
public static Bitmap createScaledBitmap(Bitmap s, int w, int h, boolean f){ s.soft(); BufferedImage o=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB); o.createGraphics().drawImage(s.im.getScaledInstance(w,h,java.awt.Image.SCALE_AREA_AVERAGING),0,0,null); return new Bitmap(o,false); }
public void eraseColor(int c){ soft(); java.awt.Graphics2D g=im.createGraphics(); g.setColor(new java.awt.Color(c)); g.fillRect(0,0,getWidth(),getHeight()); }
public int getWidth(){ return im.getWidth(); } public int getHeight(){ return im.getHeight(); }
public void getPixels(int[] p,int o,int st,int x,int y,int w,int h){ soft(); im.getRGB(x,y,w,h,p,o,st); }
public boolean compress(CompressFormat f, int q, java.io.OutputStream o){ soft(); try { return javax.imageio.ImageIO.write(im,"jpg",o); } catch (java.io.IOException e) { return false; } }
public boolean isRecycled(){ return dead; } public void recycle(){ dead=true; live.remove(this); } }
