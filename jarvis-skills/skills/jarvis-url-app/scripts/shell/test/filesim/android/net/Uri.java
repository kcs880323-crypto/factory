package android.net;
public class Uri { final String s; Uri(String s){this.s=s;} public static Uri parse(String s){return new Uri(s);} public static String encode(String s){ try { return java.net.URLEncoder.encode(s,"UTF-8").replace("+","%20"); } catch(Exception e){ return s; } } public String toString(){return s;} }
