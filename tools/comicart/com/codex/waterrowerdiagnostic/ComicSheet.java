package com.codex.waterrowerdiagnostic;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Renders COMICS art to PNG on the Mac, so panels can be reviewed without the emulator. Run it
 * through tools/comicart/run.sh:
 *
 * <pre>
 *   run.sh validate ISSUE.json...       check issues against ComicVocab and the reading limits
 *   run.sh issue ISSUE.json OUTDIR      cover, every page as the tablet lays it out, reveal stages
 *   run.sh scenes OUTDIR [name...]      every scene by time, shot and weather
 *   run.sh cast OUTDIR                  poses, expressions, shots, hair, hats, extras, types
 *   run.sh props OUTDIR                 every prop and panel effect
 *   run.sh icons OUTDIR                 every news icon and a lettered news panel
 *   run.sh letters OUTDIR               bubble styles and placement cases
 * </pre>
 *
 * Panels render at the tablet's size, 936 x 421, so what reads here reads from the seat.
 */
public final class ComicSheet {

    static final int PW = 936;
    static final int PH = 421;

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        if (args.length == 0) {
            System.out.println("usage: validate|issue|scenes|cast|props|icons|letters ...");
            System.exit(2);
        }
        switch (args[0]) {
            case "validate": System.exit(validate(Arrays.copyOfRange(args, 1, args.length))); break;
            case "issue": issue(args[1], new File(args[2])); break;
            case "scenes": scenes(new File(args[1]), Arrays.copyOfRange(args, 2, args.length)); break;
            case "cast": cast(new File(args[1])); break;
            case "props": props(new File(args[1])); break;
            case "icons": icons(new File(args[1])); break;
            case "letters": letters(new File(args[1])); break;
            default: System.out.println("unknown command " + args[0]); System.exit(2);
        }
    }

    /* ---------------------------------------------------------------- rendering */

    static BufferedImage panel(ComicIssue issue, ComicIssue.Panel p, int w, int h, ComicInk.Mode mode,
                               boolean letters, float sfxScale) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        Java2DPen pen = new Java2DPen(g);
        long t0 = System.nanoTime();
        Map<String, float[]> anchors = ComicArt.drawPanel(pen, mode, w, h, issue, p);
        long t1 = System.nanoTime();
        if (anchors.containsKey("__error")) {
            System.out.println("  !! art threw while drawing scene " + p.scene + " - see ComicArt");
        }
        if ((t1 - t0) / 1e6 > 120) {
            System.out.printf("  slow: %s/%s took %.0f ms%n", p.scene, mode, (t1 - t0) / 1e6);
        }
        if (letters) {
            for (ComicLetters.Element e : ComicLetters.layout(pen, w, h, p, anchors, sfxScale)) {
                ComicLetters.draw(pen, e, issue.palette);
            }
        }
        g.dispose();
        return img;
    }

    /** A grid of labelled cells. */
    static final class Sheet {
        final int cols;
        final int cw;
        final int ch;
        final List<BufferedImage> cells = new ArrayList<>();
        final List<String> labels = new ArrayList<>();

        Sheet(int cols, int cw, int ch) {
            this.cols = cols;
            this.cw = cw;
            this.ch = ch;
        }

        void add(BufferedImage img, String label) {
            cells.add(img);
            labels.add(label);
        }

        void write(File f) throws Exception {
            int rows = (cells.size() + cols - 1) / cols;
            int lab = 22;
            BufferedImage out = new BufferedImage(cols * (cw + 10) + 10, rows * (ch + lab + 10) + 10,
                    BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(0x202428));
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            g.setFont(new Font("Arial", Font.BOLD, 15));
            for (int k = 0; k < cells.size(); k++) {
                int x = 10 + (k % cols) * (cw + 10);
                int y = 10 + (k / cols) * (ch + lab + 10);
                g.drawImage(cells.get(k), x, y, cw, ch, null);
                g.setColor(new Color(0xE6EDF7));
                g.drawString(labels.get(k), x + 2, y + ch + 17);
            }
            g.dispose();
            f.getParentFile().mkdirs();
            ImageIO.write(out, "png", f);
            System.out.println("wrote " + f);
        }
    }

    static void png(BufferedImage img, File f) throws Exception {
        f.getParentFile().mkdirs();
        ImageIO.write(img, "png", f);
        System.out.println("wrote " + f);
    }

    /** A page as the game lays it out: 2 x 2 panels with white gutters and heavy borders. */
    static BufferedImage page(ComicIssue issue, ComicIssue.Page page, int effort) {
        int gut = 16;
        BufferedImage out = new BufferedImage(PW * 2 + gut * 3, PH * 2 + gut * 3, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(new Color(0xF4F1EA));
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        for (int k = 0; k < 4; k++) {
            ComicIssue.Panel p = page.panels[k];
            if (p == null) {
                continue;
            }
            BufferedImage img = panel(issue, p.resolve(effort), PW, PH, ComicInk.Mode.COLOUR, true, 1f);
            int x = gut + (k % 2) * (PW + gut);
            int y = gut + (k / 2) * (PH + gut);
            g.drawImage(img, x, y, null);
            g.setColor(new Color(issue.palette.ink, true));
            g.setStroke(new java.awt.BasicStroke(5f));
            g.drawRect(x, y, PW, PH);
        }
        g.dispose();
        return out;
    }

    /* ---------------------------------------------------------------- commands */

    static ComicIssue load(String path) throws Exception {
        return ComicIssue.parse(new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8));
    }

    static int validate(String[] files) throws Exception {
        int bad = 0;
        for (String f : files) {
            ComicIssue c;
            try {
                c = load(f);
            } catch (RuntimeException e) {
                System.out.println(f + ": " + e.getMessage());
                bad++;
                continue;
            }
            List<String> errs = c.validate();
            int words = 0;
            for (ComicIssue.Page p : c.pages) {
                for (ComicIssue.Panel pn : p.panels) {
                    if (pn != null) {
                        words += pn.words();
                    }
                }
            }
            System.out.printf("%s: %s, %d pages, %d panels, %d words (~%.0f min of rowing)%s%n", f, c.title,
                    c.pages.size(), c.panelCount(), words, c.panelCount() * 23 / 60.0,
                    errs.isEmpty() ? " - OK" : " - " + errs.size() + " problem(s)");
            if (c.isDaily()) {
                // A daily's sections: how many stories each, and each page's four in order.
                java.util.Map<String, Integer> count = new java.util.LinkedHashMap<>();
                StringBuilder order = new StringBuilder();
                for (ComicIssue.Page p : c.pages) {
                    order.append(order.length() == 0 ? "" : " | ");
                    for (ComicIssue.Panel pn : p.panels) {
                        int k = pn == null ? -1 : ComicVocab.category(pn.kicker);
                        String name = k >= 0 ? ComicVocab.CATEGORIES.get(k) : "?";
                        count.merge(name, 1, Integer::sum);
                        order.append(name).append(' ');
                    }
                }
                System.out.println("   daily " + c.date + ", sections " + count + ", " + c.sources.size() + " sources");
                System.out.println("   pages: " + order.toString().trim());
            }
            for (String e : errs) {
                System.out.println("   " + e);
            }
            bad += errs.isEmpty() ? 0 : 1;
        }
        return bad == 0 ? 0 : 1;
    }

    static void issue(String path, File out) throws Exception {
        ComicIssue c = load(path);
        for (String e : c.validate()) {
            System.out.println("   problem: " + e);
        }
        BufferedImage cover = new BufferedImage(600, 840, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = cover.createGraphics();
        ComicArt.drawCover(new Java2DPen(g), 600, 840, c);
        g.dispose();
        png(cover, new File(out, c.id + "-cover.png"));
        for (int p = 0; p < c.pages.size(); p++) {
            png(page(c, c.pages.get(p), 0), new File(out, String.format("%s-page%02d.png", c.id, p + 1)));
        }
        // Variants: every panel with a fast or easy version, side by side.
        Sheet v = new Sheet(3, PW / 2, PH / 2);
        for (int p = 0; p < c.pages.size(); p++) {
            for (int k = 0; k < 4; k++) {
                ComicIssue.Panel pn = c.pages.get(p).panels[k];
                if (pn == null || (pn.fast == null && pn.easy == null)) {
                    continue;
                }
                String where = "p" + (p + 1) + "." + (k + 1);
                v.add(panel(c, pn.resolve(-1), PW, PH, ComicInk.Mode.COLOUR, true, 0.7f), where + " easy");
                v.add(panel(c, pn, PW, PH, ComicInk.Mode.COLOUR, true, 1f), where + " normal");
                v.add(panel(c, pn.resolve(1), PW, PH, ComicInk.Mode.COLOUR, true, 1.3f), where + " fast");
            }
        }
        if (!v.cells.isEmpty()) {
            v.write(new File(out, c.id + "-variants.png"));
        }
        if (!c.pages.isEmpty() && c.pages.get(0).panels[0] != null) {
            ComicIssue.Panel first = c.pages.get(0).panels[0];
            Sheet s = new Sheet(4, PW / 2, PH / 2);
            s.add(panel(c, first, PW, PH, ComicInk.Mode.PENCIL, false, 1f), "pencil");
            s.add(panel(c, first, PW, PH, ComicInk.Mode.INK, false, 1f), "ink");
            s.add(panel(c, first, PW, PH, ComicInk.Mode.COLOUR, false, 1f), "colour");
            s.add(panel(c, first, PW, PH, ComicInk.Mode.COLOUR, true, 1f), "lettered");
            s.write(new File(out, c.id + "-stages.png"));
        }
    }

    static ComicIssue blank() {
        ComicIssue c = new ComicIssue();
        c.id = "sheet";
        return c;
    }

    static ComicIssue.Panel scenePanel(String scene, String time, String weather, String shot) {
        ComicIssue.Panel p = new ComicIssue.Panel();
        p.scene = scene;
        p.time = time;
        p.weather = weather;
        p.shot = shot;
        p.seed = ComicIssue.seedOf(scene + time + weather + shot);
        return p;
    }

    static void scenes(File out, String[] only) throws Exception {
        ComicIssue c = blank();
        List<String> names = only.length > 0 ? Arrays.asList(only) : ComicVocab.SCENES;
        Sheet all = new Sheet(4, PW / 3, PH / 3);
        for (String s : names) {
            if (s.equals("icon")) {
                continue;
            }
            Sheet one = new Sheet(3, PW / 2, PH / 2);
            for (String t : ComicVocab.TIMES) {
                one.add(panel(c, scenePanel(s, t, "clear", "wide"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), s + " " + t + " wide");
            }
            one.add(panel(c, scenePanel(s, "day", "clear", "medium"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), "day medium");
            one.add(panel(c, scenePanel(s, "day", "clear", "close"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), "day close");
            one.add(panel(c, scenePanel(s, "day", "clear", "wide"), PW, PH, ComicInk.Mode.INK, false, 1f), "ink pass");
            one.add(panel(c, scenePanel(s, "day", "clear", "wide"), PW, PH, ComicInk.Mode.PENCIL, false, 1f), "pencil pass");
            one.add(panel(c, scenePanel(s, "day", "rain", "wide"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), "rain");
            one.add(panel(c, scenePanel(s, "night", "snow", "wide"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), "night snow");
            one.write(new File(out, "scene-" + s + ".png"));
            all.add(panel(c, scenePanel(s, "day", "clear", "wide"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), s);
        }
        if (only.length == 0) {
            all.write(new File(out, "scenes.png"));
            Sheet weather = new Sheet(5, PW / 3, PH / 3);
            for (String s : new String[]{"sea", "city", "forest", "mountain"}) {
                for (String wx : ComicVocab.WEATHER) {
                    weather.add(panel(c, scenePanel(s, "day", wx, "wide"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), s + " " + wx);
                }
            }
            weather.write(new File(out, "weather.png"));
        }
    }

    /** A cast for the review sheets: one of each type and a few people. */
    static ComicIssue castIssue() {
        String json = "{\"id\":\"castsheet\",\"title\":\"Cast\",\"cast\":{"
                + "\"ada\":{\"name\":\"ADA\",\"type\":\"person\",\"hairStyle\":\"ponytail\",\"hair\":\"#2B1B12\",\"skin\":\"#C98B5E\",\"top\":\"#E8483B\",\"bottom\":\"#2B2F3A\"},"
                + "\"ben\":{\"name\":\"BEN\",\"type\":\"person\",\"hairStyle\":\"curly\",\"hair\":\"#D9A441\",\"skin\":\"#F1C7A5\",\"top\":\"#3A6FD8\",\"bottom\":\"#6B4A2E\",\"extras\":[\"glasses\"]},"
                + "\"kid\":{\"name\":\"PIP\",\"type\":\"person\",\"size\":\"child\",\"hairStyle\":\"spiky\",\"hair\":\"#1A1A1A\",\"skin\":\"#8D5A3B\",\"top\":\"#35D0BA\",\"bottom\":\"#3B3B6B\",\"hat\":\"cap\"},"
                + "\"big\":{\"name\":\"MOSS\",\"type\":\"person\",\"size\":\"big\",\"hairStyle\":\"bald\",\"skin\":\"#E0AC85\",\"top\":\"#5B8C3A\",\"bottom\":\"#3A2F25\",\"extras\":[\"beard\",\"apron\"]},"
                + "\"bot\":{\"name\":\"BOLT\",\"type\":\"robot\",\"species\":\"boxy\",\"top\":\"#9AA7B8\",\"accent\":\"#F0B132\"},"
                + "\"orb\":{\"name\":\"ORB\",\"type\":\"robot\",\"species\":\"round\",\"top\":\"#F4F4F4\",\"accent\":\"#35D0BA\"},"
                + "\"dot\":{\"name\":\"DOT\",\"type\":\"robot\",\"species\":\"drone\",\"top\":\"#E8483B\",\"accent\":\"#6F8CFF\"},"
                + "\"blob\":{\"name\":\"GLOOP\",\"type\":\"creature\",\"species\":\"blob\",\"top\":\"#7ED957\"},"
                + "\"ghost\":{\"name\":\"WISP\",\"type\":\"creature\",\"species\":\"ghost\",\"top\":\"#EEF4FF\"},"
                + "\"drag\":{\"name\":\"EMBER\",\"type\":\"creature\",\"species\":\"dragon\",\"top\":\"#D9453B\",\"accent\":\"#F0B132\"},"
                + "\"alien\":{\"name\":\"ZEEP\",\"type\":\"creature\",\"species\":\"alien\",\"top\":\"#9B6BD9\"},"
                + "\"mon\":{\"name\":\"FUZZ\",\"type\":\"creature\",\"species\":\"monster\",\"top\":\"#3FA7D6\"}";
        for (String a : ComicVocab.ANIMALS) {
            json += ",\"" + a + "\":{\"name\":\"" + a.toUpperCase() + "\",\"type\":\"animal\",\"species\":\"" + a + "\"}";
        }
        json += "},\"pages\":[]}";
        return ComicIssue.parse(json);
    }

    static ComicIssue.Panel castPanel(String shot, String id, String pose, String expr, String face) {
        ComicIssue.Panel p = scenePanel("white", "day", "clear", shot);
        ComicIssue.CastRef r = new ComicIssue.CastRef();
        r.id = id;
        r.x = 0.5f;
        r.pose = pose;
        r.expr = expr;
        r.face = face;
        p.cast.add(r);
        return p;
    }

    static void cast(File out) throws Exception {
        ComicIssue c = castIssue();
        Sheet poses = new Sheet(4, PW / 2, PH / 2);
        for (String pose : ComicVocab.POSES) {
            poses.add(panel(c, castPanel("wide", "ada", pose, "determined", "right"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), "pose " + pose);
        }
        poses.write(new File(out, "cast-poses.png"));
        Sheet exprs = new Sheet(4, PW / 2, PH / 2);
        for (String ex : ComicVocab.EXPRESSIONS) {
            exprs.add(panel(c, castPanel("close", "ben", "talk", ex, "right"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), "expr " + ex);
        }
        exprs.write(new File(out, "cast-expressions.png"));
        Sheet shots = new Sheet(3, PW / 2, PH / 2);
        for (String shot : ComicVocab.SHOTS) {
            ComicIssue.Panel p = castPanel(shot, "ada", "talk", "happy", "right");
            ComicIssue.CastRef r2 = new ComicIssue.CastRef();
            r2.id = "big";
            r2.x = 0.78f;
            r2.pose = "point";
            r2.expr = "angry";
            r2.face = "left";
            p.cast.get(0).x = 0.25f;
            p.cast.add(r2);
            shots.add(panel(c, p, PW, PH, ComicInk.Mode.COLOUR, false, 1f), "shot " + shot);
            shots.add(panel(c, p, PW, PH, ComicInk.Mode.INK, false, 1f), shot + " ink");
            shots.add(panel(c, p, PW, PH, ComicInk.Mode.PENCIL, false, 1f), shot + " pencil");
        }
        shots.write(new File(out, "cast-shots.png"));
        Sheet types = new Sheet(4, PW / 2, PH / 2);
        for (String id : c.cast.keySet()) {
            types.add(panel(c, castPanel("wide", id, "stand", "happy", "right"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), id + " stand");
        }
        types.write(new File(out, "cast-types.png"));
        Sheet typePoses = new Sheet(4, PW / 2, PH / 2);
        for (String id : new String[]{"bot", "drag", "cat", "gull"}) {
            for (String pose : new String[]{"walk", "jump", "sit", "cheer"}) {
                typePoses.add(panel(c, castPanel("wide", id, pose, "laugh", "right"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), id + " " + pose);
            }
        }
        typePoses.write(new File(out, "cast-type-poses.png"));
        Sheet looks = new Sheet(5, PW / 3, PH / 3);
        for (String hair : ComicVocab.HAIR) {
            ComicIssue.CastDef d = c.cast.get("ada");
            d.hairStyle = hair;
            looks.add(panel(c, castPanel("medium", "ada", "stand", "neutral", "right"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), "hair " + hair);
        }
        c.cast.get("ada").hairStyle = "short";
        for (String hat : ComicVocab.HATS) {
            c.cast.get("ada").hat = hat;
            looks.add(panel(c, castPanel("medium", "ada", "stand", "neutral", "right"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), "hat " + hat);
        }
        c.cast.get("ada").hat = "none";
        for (String x : ComicVocab.EXTRAS) {
            c.cast.get("ada").extras.clear();
            c.cast.get("ada").extras.add(x);
            looks.add(panel(c, castPanel("medium", "ada", "stand", "neutral", "right"), PW, PH, ComicInk.Mode.COLOUR, false, 1f), "extra " + x);
        }
        c.cast.get("ada").extras.clear();
        looks.write(new File(out, "cast-looks.png"));
        Sheet held = new Sheet(5, PW / 3, PH / 3);
        for (String hp : ComicVocab.HELD) {
            ComicIssue.Panel p = castPanel("wide", "ben", "stand", "happy", "right");
            p.cast.get(0).holding = hp;
            held.add(panel(c, p, PW, PH, ComicInk.Mode.COLOUR, false, 1f), "holding " + hp);
        }
        for (String f : ComicVocab.CAST_FX) {
            ComicIssue.Panel p = castPanel("medium", "ben", "stand", "worried", "right");
            p.cast.get(0).fx.add(f);
            held.add(panel(c, p, PW, PH, ComicInk.Mode.COLOUR, false, 1f), "fx " + f);
        }
        held.write(new File(out, "cast-held-fx.png"));
    }

    static void props(File out) throws Exception {
        ComicIssue c = blank();
        Sheet s = new Sheet(5, PW / 3, PH / 3);
        for (String id : ComicVocab.PROPS) {
            ComicIssue.Panel p = scenePanel("white", "day", "clear", "wide");
            ComicIssue.PropRef r = new ComicIssue.PropRef();
            r.id = id;
            r.x = 0.5f;
            r.label = "DOCK 4";
            p.props.add(r);
            s.add(panel(c, p, PW, PH, ComicInk.Mode.COLOUR, false, 1f), id);
        }
        s.write(new File(out, "props.png"));
        Sheet fx = new Sheet(4, PW / 2, PH / 2);
        for (String f : ComicVocab.PANEL_FX) {
            ComicIssue.Panel p = scenePanel("harbour", "day", "clear", "wide");
            p.fx.add(f);
            fx.add(panel(c, p, PW, PH, ComicInk.Mode.COLOUR, false, 1f), "fx " + f);
        }
        fx.write(new File(out, "panel-fx.png"));
    }

    static void icons(File out) throws Exception {
        ComicIssue c = blank();
        Sheet s = new Sheet(6, PW / 4, PH / 4 + 60);
        for (String id : ComicVocab.ICONS) {
            ComicIssue.Panel p = scenePanel("icon", "day", "clear", "wide");
            p.icon = id;
            s.add(panel(c, p, PW, PH, ComicInk.Mode.COLOUR, false, 1f), id);
        }
        s.write(new File(out, "icons.png"));
        ComicIssue.Panel p = scenePanel("icon", "day", "clear", "wide");
        p.icon = "rocket";
        p.headline = "A small rocket reaches orbit on its third try";
        p.kicker = "SPACE";
        p.caption = "Friday, from a launch site on the coast.";
        png(panel(c, p, PW, PH, ComicInk.Mode.COLOUR, true, 1f), new File(out, "icon-panel.png"));
    }

    static void letters(File out) throws Exception {
        ComicIssue c = castIssue();
        Sheet s = new Sheet(2, PW, PH);
        String[][] cases = {
                {"wide", "say", "Row harder! The tide is turning and the gate closes at dawn.", "say", "I AM rowing harder."},
                {"medium", "shout", "THAT IS MY BOAT!", "whisper", "Is it, though?"},
                {"close", "think", "If I miss this catch, we lose the race.", "radio", "Base to boat: you have forty seconds."},
                {"wide", "say", "Short.", "say", "A much longer line that has to wrap across several lines in the bubble."},
        };
        for (String[] k : cases) {
            ComicIssue.Panel p = scenePanel("harbour", "dusk", "clear", k[0]);
            ComicIssue.CastRef a = new ComicIssue.CastRef();
            a.id = "ada";
            a.x = 0.3f;
            a.pose = "talk";
            a.expr = "determined";
            ComicIssue.CastRef b = new ComicIssue.CastRef();
            b.id = "ben";
            b.x = 0.72f;
            b.face = "left";
            b.pose = "point";
            b.expr = "surprised";
            p.cast.add(a);
            p.cast.add(b);
            p.caption = "Meanwhile, at the far end of the harbour wall...";
            ComicIssue.Say s1 = new ComicIssue.Say();
            s1.who = "ada";
            s1.style = k[1];
            s1.text = k[2];
            ComicIssue.Say s2 = new ComicIssue.Say();
            s2.who = "ben";
            s2.style = k[3];
            s2.text = k[4];
            p.say.add(s1);
            p.say.add(s2);
            p.sfx = "SPLASH";
            s.add(panel(c, p, PW, PH, ComicInk.Mode.COLOUR, true, 1f), k[0] + " " + k[1] + "/" + k[3]);
        }
        s.write(new File(out, "letters.png"));
    }
}
