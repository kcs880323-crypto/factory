package android.graphics;
public class Path { public float x0,y0,x1,y1; public int turns; public void moveTo(float x,float y){x0=x1=x;y0=y1=y;} public void lineTo(float x,float y){ if(y==y1&&x!=x1) turns++; x1=x;y1=y;} }
