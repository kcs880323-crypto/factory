package app.jarvis.urlapp;
public class Dump { public static void main(String[] a) throws Exception {
 org.json.JSONObject o=new org.json.JSONObject();
 String said="\"따옴표\" 랑 \\ 랑\n줄 </script> \u2028 끝 ${x} `y` '; alert(1); //";
 o.put("said",said); o.put("host",CoachJarvis.hostJs(a[0],"KEY")); o.put("ask",CoachJarvis.askJs(said,false)); o.put("on",CoachJarvis.hearJs(true,said)); o.put("off",CoachJarvis.hearJs(false,""));
 System.out.println(o); } }
