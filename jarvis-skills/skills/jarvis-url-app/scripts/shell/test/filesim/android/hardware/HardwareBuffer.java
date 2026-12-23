package android.hardware;
public final class HardwareBuffer { public static int open; public final java.awt.image.BufferedImage im; public boolean closed; public HardwareBuffer(java.awt.image.BufferedImage i){ im=i; open++; } public void close(){ if(!closed) open--; closed=true; } }
