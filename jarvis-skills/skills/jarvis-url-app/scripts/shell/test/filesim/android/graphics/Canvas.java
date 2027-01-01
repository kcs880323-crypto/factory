package android.graphics;
public class Canvas { final java.awt.Graphics2D g; public Canvas(Bitmap b){ b.soft(); g=b.im.createGraphics(); g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR); }
public void scale(float x, float y){ g.scale(x,y); }
public void drawBitmap(Bitmap b, Rect s, Rect d, Paint p){ b.soft(); if(s==null) s=new Rect(0,0,b.getWidth(),b.getHeight()); g.drawImage(b.im, d.left,d.top,d.right,d.bottom, s.left,s.top,s.right,s.bottom, null); }
public void drawRect(Rect r, Paint p){ g.setColor(new java.awt.Color(p.color)); g.fillRect(r.left,r.top,r.width(),r.height()); } }
