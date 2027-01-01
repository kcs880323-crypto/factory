package android.os;
import java.util.*;
public class Bundle { final Map<String, Object> m = new HashMap<>();
    public Object get(String k) { return m.get(k); }
    public void putCharSequence(String k, CharSequence v) { m.put(k, v); } public CharSequence getCharSequence(String k) { return (CharSequence) m.get(k); }
    public void putString(String k, String v) { m.put(k, v); } public String getString(String k) { Object o = m.get(k); return o == null ? null : o.toString(); }
    public void putBoolean(String k, boolean v) { m.put(k, v); } public boolean getBoolean(String k) { return Boolean.TRUE.equals(m.get(k)); } public boolean getBoolean(String k, boolean d) { return m.containsKey(k) ? getBoolean(k) : d; }
    public Parcelable[] getParcelableArray(String k) { return (Parcelable[]) m.get(k); }
    public void putInt(String k, int v) { m.put(k, v); } public int getInt(String k) { Object o = m.get(k); return o == null ? 0 : (Integer) o; } }
