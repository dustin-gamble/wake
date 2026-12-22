package android.os;
public class Handler {
    static final class Job { final long at, seq; final Runnable r; Job(long at, long seq, Runnable r) { this.at = at; this.seq = seq; this.r = r; } }
    static final java.util.PriorityQueue<Job> Q = new java.util.PriorityQueue<>((a, b) -> a.at != b.at ? Long.compare(a.at, b.at) : Long.compare(a.seq, b.seq));
    static long seq;
    public Handler() { }
    public Handler(Looper l) { }
    public boolean post(Runnable r) { return postDelayed(r, 0); }
    public boolean postDelayed(Runnable r, long ms) { Q.add(new Job(replay.VClock.now() + ms, seq++, r)); return true; }
    public void removeCallbacks(Runnable r) { Q.removeIf(j -> j.r == r); }
    public void removeCallbacksAndMessages(Object o) { Q.clear(); }
    /** For the harness: everything due by now. */
    public static void runDue() { long t = replay.VClock.now(); while (!Q.isEmpty() && Q.peek().at <= t) Q.poll().r.run(); }
}
