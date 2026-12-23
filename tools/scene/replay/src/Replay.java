package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;

import java.io.*;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

import replay.VClock;

/**
 * Rows a real game class on the Mac: the simulated rower's bytes through the real protocol, the game's own
 * frame loop, virtual time. Records what the game sends its page, photographs its panels, and writes down
 * every number the game holds ten times a second so two versions of it can be compared.
 */
public final class Replay {

    static final class Act extends Context implements ScenePage.Host {
        @Override public void onSceneReport(String scene, String stage, String detail) { System.out.println("  report " + scene + " " + stage + ": " + detail); }
    }

    public static void main(String[] a) throws Exception {
        if (a[0].equals("compare")) { compare(a); return; }
        Map<String, List<String>> o = new HashMap<>();
        for (int i = 0; i < a.length; i++) {
            if (a[i].startsWith("--")) o.computeIfAbsent(a[i].substring(2), k -> new ArrayList<>()).add(i + 1 < a.length && !a[i + 1].startsWith("--") ? a[++i] : "");
        }
        double secs = Double.parseDouble(one(o, "secs", "100"));
        double fps = Double.parseDouble(one(o, "fps", "60"));
        if (o.containsKey("date")) VClock.ms = java.time.LocalDateTime.parse(one(o, "date", "") + "T17:00:00").toInstant(java.time.ZoneOffset.UTC).toEpochMilli();
        String page = one(o, "page", "yes");
        if (page.equals("no")) { WebView.bootMs = WebView.readyMs = -1; }
        Act act = new Act();
        PersonalBests bests = new PersonalBests(act);
        for (String s : o.getOrDefault("pref", List.of())) {
            int e = s.indexOf('='); String k = s.substring(0, e), v = s.substring(e + 1);
            if (v.startsWith("\"")) bests.putString(k, v.substring(1, v.length() - 1)); else bests.putFloat(k, Float.parseFloat(v));
        }
        S4Protocol protocol = new S4Protocol((p, s) -> { });
        DemoRower demo = new DemoRower(Double.parseDouble(one(o, "watts", "130")));
        GameView game = make(one(o, "game", "CANYON"), act, bests);
        View over = pageOf(game);
        game.setProfile(new RowerProfile());
        game.setMeter(protocol.meter());
        // --call setRaceMeters=500, --call nextOpponent: what a chip in the header does before the game starts.
        for (String s : o.getOrDefault("call", List.of())) call(game, s);
        List<String> feed = new ArrayList<>();
        final double[] now = {0};
        int[] bytesSent = {0};
        WebView.ear = js -> { bytesSent[0] += js.length(); feed.add("[" + String.format(Locale.US, "%.3f", now[0]) + "," + quote(js) + "]"); };
        TreeMap<Double, MotionEvent> taps = new TreeMap<>();
        for (String s : o.getOrDefault("tap", List.of())) { String[] p = s.split("[:,]"); taps.put(Double.parseDouble(p[0]), new MotionEvent(0, Float.parseFloat(p[1]), Float.parseFloat(p[2]))); }
        TreeSet<Double> hudAt = times(one(o, "hud", "")), picAt = times(one(o, "pic", ""));
        Path out = Path.of(one(o, "out", ".")); Files.createDirectories(out);
        double pause = Double.parseDouble(one(o, "stop", "1e9")), resume = Double.parseDouble(one(o, "resume", "1e9")), fail = page.startsWith("fail:") ? Double.parseDouble(page.substring(5)) : 1e9;

        Trace trace = new Trace();
        long t0 = VClock.ms; double tick = 0, nextStatus = 0, nextSample = 0; int frames = 0, huds = 0; long spent = 0, worst = 0; String error = null;
        StringBuilder sb = new StringBuilder(); Canvas quiet = new Canvas(true);
        game.start();
        for (int i = 1; i / fps <= secs; i++) {
            double t = i / fps; now[0] = t;
            while (tick + 0.025 <= t) {
                tick += 0.025; VClock.ms = t0 + Math.round(tick * 1000);
                sb.setLength(0); demo.step25(sb);
                if (sb.length() > 0) { byte[] b = sb.toString().getBytes(StandardCharsets.US_ASCII); protocol.accept(b, b.length); }
            }
            VClock.ms = t0 + Math.round(t * 1000);
            if (t >= pause && t < resume) { if (game.isRunning()) game.stop(); Handler.runDue(); continue; }
            if (t >= resume && !game.isRunning()) game.resume();
            if (t >= nextStatus) {
                nextStatus = t + 0.12;
                S4Protocol.Status s = protocol.snapshot();
                boolean driving = s.stillRowing && s.speedUnchangedMs < 1200;
                if (s.speedUnchangedMs > 4000 && s.flywheelMoving && s.pulseEffort > 0.02) driving = true;
                game.onStatus(s, driving);
            }
            // Finger down and up: CANYON acts on the first, RIVER on the second.
            while (!taps.isEmpty() && taps.firstKey() <= t) { MotionEvent e = taps.pollFirstEntry().getValue(); game.onTouchEvent(e); game.onTouchEvent(new MotionEvent(1, e.getX(), e.getY())); }
            if (t >= fail) { fail = 1e9; if (WebView.last != null) WebView.last.say("fail", "asked by the harness"); }
            Handler.runDue();
            List<Choreographer.FrameCallback> due = new ArrayList<>(Choreographer.getInstance().due); Choreographer.getInstance().due.clear();
            long w0 = System.nanoTime();
            for (Choreographer.FrameCallback f : due) f.doFrame(VClock.nanos());
            boolean pic = !picAt.isEmpty() && picAt.first() <= t;
            if (game.dirty) {
                Bitmap bm = pic ? Bitmap.createBitmap(View.W, View.H, null) : null;
                game.paintNow(pic ? new Canvas(bm) : quiet);
                if (pic) { save(bm, out.resolve("pic-" + stamp(picAt.pollFirst()) + ".png")); }
            } else if (pic) { System.out.println("  no flat picture at " + picAt.pollFirst() + " s: the page covers it"); }
            if (over instanceof ViewGroup && over.getVisibility() == View.VISIBLE) {
                View hud = ((ViewGroup) over).getChildAt(((ViewGroup) over).getChildCount() - 1);
                if (hud.dirty) { huds++; hud.paintNow(quiet); }
                if (!hudAt.isEmpty() && hudAt.first() <= t) { Bitmap bm = Bitmap.createBitmap(View.W, View.H, null); hud.paintNow(new Canvas(bm)); save(bm, out.resolve("hud-" + stamp(hudAt.pollFirst()) + ".png")); }
            }
            long w = System.nanoTime() - w0; spent += w; worst = Math.max(worst, w); frames++;
            if (t >= nextSample) { nextSample += 0.1; trace.sample(t, game, bests); }
        }
        game.stop();
        for (int i = 0; i < 100; i++) { VClock.ms += 16; Handler.runDue(); }
        trace.sample(secs + 2, game, bests);
        System.out.printf(Locale.US, "%d frames, %.2f ms each (worst %.1f), %d messages %d bytes each, panels drawn %.1f a second, pages made %d still alive %d%n",
                frames, spent / 1e6 / frames, worst / 1e6, feed.size(), feed.isEmpty() ? 0 : bytesSent[0] / feed.size(), huds / secs, WebView.made, WebView.live);
        if (o.containsKey("feed")) Files.writeString(out.resolve(one(o, "feed", "feed.json").isEmpty() ? "feed.json" : one(o, "feed", "")), "[" + String.join(",\n", feed) + "]");
        if (o.containsKey("trace")) trace.write(out.resolve(one(o, "trace", "")));
        System.out.println("records " + bests.all());
    }

    static String one(Map<String, List<String>> o, String k, String d) { return o.containsKey(k) ? o.get(k).get(o.get(k).size() - 1) : d; }
    static TreeSet<Double> times(String s) { TreeSet<Double> t = new TreeSet<>(); for (String x : s.split(",")) if (!x.isEmpty()) t.add(Double.parseDouble(x)); return t; }
    static String stamp(double t) { return String.format(Locale.US, "%06.1f", t); }
    static void save(Bitmap b, Path p) throws IOException { javax.imageio.ImageIO.write(b.im, "png", p.toFile()); }
    static String quote(String s) { return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""; }

    static GameView make(String n, Context c, PersonalBests b) throws Exception {
        String k = Map.of("CANYON", "CanyonFlightGame", "DRIVE", "CanyonChaseGame", "RIVER", "RiverExplorerGame", "ZOMBIE", "ZombieRunGame", "RACE", "GhostRaceGame", "PACK", "HeadRaceGame").getOrDefault(n, n);
        var ctor = Class.forName("com.codex.waterrowerdiagnostic." + k).getDeclaredConstructor(Context.class, PersonalBests.class); ctor.setAccessible(true);
        return (GameView) ctor.newInstance(c, b);
    }

    static void call(GameView g, String s) throws Exception {
        String[] p = s.split("=");
        for (Class<?> c = g.getClass(); c != View.class; c = c.getSuperclass()) for (var m : c.getDeclaredMethods()) {
            if (!m.getName().equals(p[0]) || m.getParameterCount() != p.length - 1) continue;
            m.setAccessible(true);
            if (p.length == 1) { m.invoke(g); return; }
            Class<?> t = m.getParameterTypes()[0];
            m.invoke(g, t == int.class ? (Object) Integer.parseInt(p[1]) : t == float.class ? (Object) Float.parseFloat(p[1]) : t == boolean.class ? (Object) Boolean.parseBoolean(p[1]) : p[1]); return;
        }
        throw new IllegalArgumentException("no method " + s);
    }

    static View pageOf(GameView g) throws Exception {
        try { var m = GameView.class.getDeclaredMethod("pageView"); m.setAccessible(true); return (View) m.invoke(g); } catch (NoSuchMethodException e) { return null; }
    }

    /* ---------- every number the game holds ---------- */

    static final class Trace {
        final List<Double> at = new ArrayList<>();
        final TreeMap<String, long[]> v = new TreeMap<>();
        final TreeMap<String, Character> kind = new TreeMap<>();
        static final long GONE = 0x7ff8dead0000beefL;

        void sample(double t, GameView g, PersonalBests b) throws IllegalAccessException {
            at.add(t);
            for (Class<?> c = g.getClass(); c != View.class; c = c.getSuperclass()) fields("", g, c, 0);
            for (Map.Entry<String, ?> e : b.all().entrySet()) value("record:" + e.getKey(), e.getValue(), 0);
        }

        void fields(String at, Object o, Class<?> c, int depth) throws IllegalAccessException {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) continue;
                f.setAccessible(true);
                value(at + f.getName(), f.get(o), depth);
            }
        }

        void value(String p, Object x, int depth) throws IllegalAccessException {
            if (x == null) { put(p, 'n', 0); return; }
            if (x instanceof Float || x instanceof Double) { put(p, 'd', Double.doubleToLongBits(((Number) x).doubleValue())); return; }
            if (x instanceof Integer || x instanceof Long || x instanceof Short || x instanceof Byte) { put(p, 'i', ((Number) x).longValue()); return; }
            if (x instanceof Boolean) { put(p, 'b', (Boolean) x ? 1 : 0); return; }
            if (x instanceof String) { put(p, 's', hash(x.toString())); return; }
            if (depth > 4) return;
            if (x.getClass().isArray()) {
                int n = Array.getLength(x);
                if (x.getClass().getComponentType().isPrimitive() && n > 24) { long h = n; for (int i = 0; i < n; i++) h = h * 1099511628211L + Array.get(x, i).hashCode(); put(p + "[*]", 'h', h); return; }
                for (int i = 0; i < n; i++) value(p + "[" + i + "]", Array.get(x, i), depth + 1);
                return;
            }
            if (x instanceof Map) { put(p + ".size", 'i', ((Map<?, ?>) x).size()); TreeMap<String, Object> m = new TreeMap<>(); for (Map.Entry<?, ?> e : ((Map<?, ?>) x).entrySet()) m.put(String.valueOf(e.getKey()), e.getValue()); long h = 7; for (String k : m.keySet()) h = h * 31 + hash(k); put(p + ".keys", 'h', h); return; }
            if (x instanceof Set) { long h = 0; for (Object e : (Set<?>) x) h += hash(String.valueOf(e)); put(p + ".set", 'h', h); return; }
            if (x instanceof List) { put(p + ".size", 'i', ((List<?>) x).size()); int i = 0; for (Object e : (List<?>) x) { if (i > 60) break; value(p + "[" + i++ + "]", e, depth + 1); } return; }
            if (x instanceof Enum) { put(p, 's', hash(x.toString())); return; }
            String n = x.getClass().getName();
            // The game's own small records (Gate, Fork, Seg, Traffic...), its boat and its effects.
            if (n.startsWith("com.codex.") && (n.contains("$") && !n.contains("ScenePage") && !n.contains("Lambda") || n.endsWith("BoatSpeedModel")) && !n.contains("S4Protocol")) fields(p + ".", x, x.getClass(), depth + 1);
        }

        static long hash(String s) { long h = 1125899906842597L; for (int i = 0; i < s.length(); i++) h = 31 * h + s.charAt(i); return h; }

        void put(String p, char k, long x) {
            long[] a = v.get(p); int n = at.size();
            if (a == null) { a = new long[256]; Arrays.fill(a, GONE); v.put(p, a); }
            if (a.length < n) { int was = a.length; a = Arrays.copyOf(a, n * 2); Arrays.fill(a, was, a.length, GONE); v.put(p, a); }
            a[n - 1] = x; kind.put(p, k);
        }

        void write(Path f) throws IOException {
            try (DataOutputStream d = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(f))))) {
                d.writeInt(at.size()); for (double t : at) d.writeDouble(t);
                d.writeInt(v.size());
                for (Map.Entry<String, long[]> e : v.entrySet()) { d.writeUTF(e.getKey()); d.writeChar(kind.get(e.getKey())); long[] a = e.getValue(); for (int i = 0; i < at.size(); i++) d.writeLong(i < a.length ? a[i] : GONE); }
            }
        }

        static Trace read(String f) throws IOException {
            Trace t = new Trace();
            try (DataInputStream d = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(Path.of(f)))))) {
                int n = d.readInt(); for (int i = 0; i < n; i++) t.at.add(d.readDouble());
                int m = d.readInt(); for (int k = 0; k < m; k++) { String p = d.readUTF(); t.kind.put(p, d.readChar()); long[] a = new long[n]; for (int i = 0; i < n; i++) a[i] = d.readLong(); t.v.put(p, a); }
            }
            return t;
        }

        String show(String p, long x) { char k = kind.getOrDefault(p, 'n'); return x == GONE ? "(none)" : k == 'd' ? String.valueOf(Double.longBitsToDouble(x)) : k == 'b' ? String.valueOf(x == 1) : k == 'i' ? String.valueOf(x) : k == 'n' ? "null" : "#" + Long.toHexString(x); }
    }

    /** compare OLD NEW [drawing-only regex]: every field that ever differed; exit 1 if one outside the regex did. */
    static void compare(String[] a) throws IOException {
        Trace x = Trace.read(a[1]), y = Trace.read(a[2]); String skip = a.length > 3 ? a[3] : "(?!)";
        TreeMap<String, String> bad = new TreeMap<>(), drawing = new TreeMap<>(); int same = 0; TreeSet<String> onlyOld = new TreeSet<>(), onlyNew = new TreeSet<>();
        for (String p : x.v.keySet()) {
            String base = p.replaceAll("\\[\\d+\\]", "[]"), root = p.replaceAll("[.\\[].*", "");
            boolean d = root.matches(skip) || base.matches(skip);
            if (!y.v.containsKey(p)) { boolean ever = false; for (long q : x.v.get(p)) ever |= q != Trace.GONE; if (ever) onlyOld.add(base + (d ? "" : "  <-- not listed as drawing")); if (!d) bad.putIfAbsent(base, "gone from the new version"); continue; }
            long[] u = x.v.get(p), v = y.v.get(p); int i = 0, n = Math.min(u.length, v.length); while (i < n && u[i] == v[i]) i++;
            if (i == n) { same++; continue; }
            (d ? drawing : bad).putIfAbsent(base, String.format(Locale.US, "from %.1f s: %s -> %s", x.at.get(i), x.show(p, u[i]), y.show(p, v[i])));
        }
        for (String p : y.v.keySet()) if (!x.v.containsKey(p)) onlyNew.add(p.replaceAll("\\[\\d+\\]", "[]"));
        System.out.println(same + " values equal over " + x.at.size() + " samples; drawing-only fields that differ: " + drawing.keySet());
        if (!onlyOld.isEmpty()) System.out.println("only in the old version: " + onlyOld);
        if (!onlyNew.isEmpty()) System.out.println("only in the new version: " + onlyNew);
        for (Map.Entry<String, String> e : bad.entrySet()) System.out.println("DIFFERS " + e.getKey() + "  " + e.getValue());
        System.out.println(bad.isEmpty() ? "RULES UNCHANGED" : bad.size() + " RULE FIELDS CHANGED");
        System.exit(bad.isEmpty() ? 0 : 1);
    }
}
