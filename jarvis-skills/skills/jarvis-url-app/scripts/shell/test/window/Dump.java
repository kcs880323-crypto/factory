package app.jarvis.urlapp;
public class Dump { public static void main(String[] a) throws Exception {
 org.json.JSONObject o=new org.json.JSONObject();
 String said="\"따옴표\" 랑 \\ 랑\n줄 </script> \u2028 끝 ${x} `y` '; alert(1); //";
 o.put("said",said); o.put("host",CoachJarvis.hostJs(a[0],"KEY")); o.put("ask",CoachJarvis.askJs(said,false)); o.put("on",CoachJarvis.hearJs(true,said)); o.put("off",CoachJarvis.hearJs(false,""));
 String js=new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(a[1])),"UTF-8");
 o.put("place",CoachJarvis.placeJs(a[0],"KEY",js)); o.put("max",CoachJarvis.floatJs(420,false)); o.put("fold",CoachJarvis.floatJs(0,true)); o.put("blur",CoachJarvis.BLUR); o.put("sound",CoachJarvis.soundJs(a[0],"KEY")); o.put("heard",CoachJarvis.heardJs("응 \"알겠어\" 고마워")); o.put("ear",CoachJarvis.earJs("resting")); o.put("quiet",CoachJarvis.quietJs(true)); o.put("loud",CoachJarvis.quietJs(false));
 System.out.println(o); } }
