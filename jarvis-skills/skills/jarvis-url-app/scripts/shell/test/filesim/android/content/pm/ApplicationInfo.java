package android.content.pm; public class ApplicationInfo { public String p; public int category=-1; public CharSequence loadLabel(PackageManager m){ return m.getApplicationLabel(this); } }
