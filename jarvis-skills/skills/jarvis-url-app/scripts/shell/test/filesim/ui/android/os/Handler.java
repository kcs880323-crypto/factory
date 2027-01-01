package android.os;
/** post 는 바로, postDelayed 는 적어 두고 시험이 시간을 보낸다 (Ui.pass). */
public class Handler {
    public interface Callback { boolean handleMessage(Message m); }
    public Handler() { } public Handler(Looper l) { }
    public final boolean post(Runnable r) { if (sim.Ui.hold == this) sim.Ui.held.add(r); else r.run(); return true; }
    public final boolean postDelayed(Runnable r, long ms) { sim.Ui.later(r, ms); return true; }
    public final void removeCallbacks(Runnable r) { sim.Ui.drop(r); }
    public final void removeCallbacksAndMessages(Object o) { sim.Ui.drop(null); }
}
