package com.fivecord.util.anim;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Shader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A small Lottie (Bodymovin JSON) player, enough for Discord's built-in stickers: shape,
 * solid, null and pre-composition layers; parenting; masks (add/subtract/intersect);
 * alpha mattes; groups, paths, rectangles, ellipses, stars/polygons; fills, strokes,
 * linear/radial gradients, dashes, trim paths; keyframes with bezier easing, hold
 * keyframes and spatial (curved) position paths. Expressions, text, images, effects and
 * 3D are not supported; those parts are skipped.
 */
public final class Lottie implements AnimDrawable.Frames {
    final float w, h, fr, ip, op;
    final List<Layer> layers;
    final Map<String, Comp> assets = new HashMap<>();

    static final class Comp { List<Layer> layers; }

    private Lottie(JSONObject o) {
        w = (float) o.optDouble("w", 512);
        h = (float) o.optDouble("h", 512);
        fr = (float) Math.max(1, o.optDouble("fr", 30));
        ip = (float) o.optDouble("ip", 0);
        op = (float) o.optDouble("op", 60);
        JSONArray as = o.optJSONArray("assets");
        if (as != null) for (int i = 0; i < as.length(); i++) {
            JSONObject a = as.optJSONObject(i);
            if (a == null || !a.has("layers")) continue;
            Comp c = new Comp();
            c.layers = layers(a.optJSONArray("layers"));
            assets.put(a.optString("id"), c);
        }
        layers = layers(o.optJSONArray("layers"));
    }

    public static Lottie parse(String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (!o.has("layers")) return null;
            return new Lottie(o);
        } catch (Throwable e) {
            return null;
        }
    }

    @Override public int width() { return Math.round(w); }
    @Override public int height() { return Math.round(h); }
    @Override public long duration() { return op > ip ? (long) ((op - ip) * 1000 / fr) : 0; }
    @Override public long nextDelay(long t) { return Math.max(33, (long) (1000 / fr)); }

    @Override public void render(Canvas c, long t) {
        float frame = ip + t * fr / 1000f;
        if (frame >= op) frame = op - 0.001f;
        c.save();
        c.clipRect(0, 0, w, h);
        drawLayers(c, layers, frame);
        c.restore();
    }

    // =========================================================================================
    // Model
    // =========================================================================================

    static List<Layer> layers(JSONArray a) {
        List<Layer> out = new ArrayList<>();
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) out.add(new Layer(o));
        }
        Map<Integer, Layer> byInd = new HashMap<>();
        for (Layer l : out) byInd.put(l.ind, l);
        for (int i = 0; i < out.size(); i++) {
            Layer l = out.get(i);
            if (l.parentInd != null) l.parent = byInd.get(l.parentInd);
            if (l.tt > 0) {
                if (l.tp != null) l.matte = byInd.get(l.tp);
                else if (i > 0) l.matte = out.get(i - 1);
            }
        }
        return out;
    }

    static final class Layer {
        final int ty, ind, tt, td;
        final Integer parentInd, tp;
        Layer parent, matte;
        final float ip, op, st, sr;
        final boolean hidden;
        final Transform ks;
        final List<Shape> shapes;
        final String refId;
        final float pw, ph;
        final Prop tm;
        final int solidColor;
        final float sw, sh;
        final List<Mask> masks = new ArrayList<>();

        Layer(JSONObject o) {
            ty = o.optInt("ty", -1);
            ind = o.optInt("ind", -1);
            parentInd = o.has("parent") ? o.optInt("parent") : null;
            tp = o.has("tp") ? o.optInt("tp") : null;
            tt = o.optInt("tt", 0);
            td = o.optInt("td", 0);
            ip = (float) o.optDouble("ip", 0);
            op = (float) o.optDouble("op", 99999);
            st = (float) o.optDouble("st", 0);
            sr = (float) o.optDouble("sr", 1);
            hidden = o.optBoolean("hd", false);
            ks = new Transform(o.optJSONObject("ks"));
            shapes = ty == 4 ? shapes(o.optJSONArray("shapes")) : null;
            refId = o.optString("refId", null);
            pw = (float) o.optDouble("w", 0);
            ph = (float) o.optDouble("h", 0);
            tm = o.has("tm") ? Prop.of(o.optJSONObject("tm")) : null;
            solidColor = ty == 1 ? parseHex(o.optString("sc", "#000000")) : 0;
            sw = (float) o.optDouble("sw", 0);
            sh = (float) o.optDouble("sh", 0);
            if (o.optBoolean("hasMask", false) || o.has("masksProperties")) {
                JSONArray m = o.optJSONArray("masksProperties");
                if (m != null) for (int i = 0; i < m.length(); i++) {
                    JSONObject mo = m.optJSONObject(i);
                    if (mo != null) masks.add(new Mask(mo));
                }
            }
        }
    }

    static final class Mask {
        final String mode;
        final boolean inv;
        final PathProp pt;
        final Prop o;
        Mask(JSONObject m) {
            mode = m.optString("mode", "a");
            inv = m.optBoolean("inv", false);
            pt = PathProp.of(m.optJSONObject("pt"));
            o = Prop.of(m.optJSONObject("o"));
        }
    }

    static final class Transform {
        final Prop a, p, px, py, s, r, o, sk, sa;
        Transform(JSONObject t) {
            if (t == null) t = new JSONObject();
            a = Prop.of(t.optJSONObject("a"));
            JSONObject po = t.optJSONObject("p");
            if (po != null && po.optBoolean("s", false)) {
                p = null;
                px = Prop.of(po.optJSONObject("x"));
                py = Prop.of(po.optJSONObject("y"));
            } else {
                p = Prop.of(po);
                px = py = null;
            }
            s = Prop.of(t.optJSONObject("s"));
            Prop rot = Prop.of(t.optJSONObject("r"));
            if (rot == null) rot = Prop.of(t.optJSONObject("rz"));
            r = rot;
            o = Prop.of(t.optJSONObject("o"));
            sk = Prop.of(t.optJSONObject("sk"));
            sa = Prop.of(t.optJSONObject("sa"));
        }

        void apply(Matrix m, float f) {
            float x, y;
            if (p != null) { float[] v = p.get(f); x = v[0]; y = v.length > 1 ? v[1] : 0; }
            else { x = px != null ? px.get(f)[0] : 0; y = py != null ? py.get(f)[0] : 0; }
            m.preTranslate(x, y);
            if (r != null) m.preRotate(r.get(f)[0]);
            if (sk != null) {
                float skew = sk.get(f)[0];
                if (skew != 0) {
                    float axis = sa != null ? sa.get(f)[0] : 0;
                    m.preRotate(-axis);
                    m.preSkew((float) Math.tan(Math.toRadians(-skew)), 0);
                    m.preRotate(axis);
                }
            }
            if (s != null) { float[] v = s.get(f); m.preScale(v[0] / 100f, (v.length > 1 ? v[1] : v[0]) / 100f); }
            if (a != null) { float[] v = a.get(f); m.preTranslate(-v[0], -(v.length > 1 ? v[1] : 0)); }
        }

        float opacity(float f) { return o != null ? clamp01(o.get(f)[0] / 100f) : 1f; }
    }

    // ---- shapes ----------------------------------------------------------------------------

    static List<Shape> shapes(JSONArray a) {
        List<Shape> out = new ArrayList<>();
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optBoolean("hd", false)) continue;
            Shape s = Shape.of(o);
            if (s != null) out.add(s);
        }
        return out;
    }

    static abstract class Shape {
        static Shape of(JSONObject o) {
            switch (o.optString("ty")) {
                case "gr": return new Group(o);
                case "sh": return new PathShape(o);
                case "rc": return new RectShape(o);
                case "el": return new Ellipse(o);
                case "sr": return new Star(o);
                case "fl": return new Fill(o);
                case "st": return new Stroke(o);
                case "gf": return new GradFill(o, false);
                case "gs": return new GradFill(o, true);
                case "tr": return new TrShape(o);
                case "tm": return new Trim(o);
                default: return null;
            }
        }
    }

    interface Geometry { void addTo(Path out, float f, Path tmp); }

    static final class Group extends Shape {
        final List<Shape> it;
        final TrShape tr;
        Group(JSONObject o) {
            it = shapes(o.optJSONArray("it"));
            TrShape t = null;
            for (Shape s : it) if (s instanceof TrShape) t = (TrShape) s;
            tr = t;
        }
    }

    static final class TrShape extends Shape {
        final Transform t;
        TrShape(JSONObject o) { t = new Transform(o); }
    }

    static final class PathShape extends Shape implements Geometry {
        final PathProp ks;
        PathShape(JSONObject o) { ks = PathProp.of(o.optJSONObject("ks")); }
        @Override public void addTo(Path out, float f, Path tmp) { if (ks != null) ks.get(f).addTo(out); }
    }

    static final class RectShape extends Shape implements Geometry {
        final Prop p, s, r;
        RectShape(JSONObject o) { p = Prop.of(o.optJSONObject("p")); s = Prop.of(o.optJSONObject("s")); r = Prop.of(o.optJSONObject("r")); }
        @Override public void addTo(Path out, float f, Path tmp) {
            float[] pv = p != null ? p.get(f) : new float[]{0, 0};
            float[] sv = s != null ? s.get(f) : new float[]{0, 0};
            float rr = r != null ? r.get(f)[0] : 0;
            RectF rect = new RectF(pv[0] - sv[0] / 2, pv[1] - sv[1] / 2, pv[0] + sv[0] / 2, pv[1] + sv[1] / 2);
            rr = Math.min(rr, Math.min(sv[0], sv[1]) / 2);
            if (rr > 0) out.addRoundRect(rect, rr, rr, Path.Direction.CW); else out.addRect(rect, Path.Direction.CW);
        }
    }

    static final class Ellipse extends Shape implements Geometry {
        final Prop p, s;
        Ellipse(JSONObject o) { p = Prop.of(o.optJSONObject("p")); s = Prop.of(o.optJSONObject("s")); }
        @Override public void addTo(Path out, float f, Path tmp) {
            float[] pv = p != null ? p.get(f) : new float[]{0, 0};
            float[] sv = s != null ? s.get(f) : new float[]{0, 0};
            out.addOval(new RectF(pv[0] - sv[0] / 2, pv[1] - sv[1] / 2, pv[0] + sv[0] / 2, pv[1] + sv[1] / 2), Path.Direction.CW);
        }
    }

    static final class Star extends Shape implements Geometry {
        final int sy;
        final Prop p, pt, or, ir, r;
        Star(JSONObject o) {
            sy = o.optInt("sy", 1);
            p = Prop.of(o.optJSONObject("p")); pt = Prop.of(o.optJSONObject("pt"));
            or = Prop.of(o.optJSONObject("or")); ir = Prop.of(o.optJSONObject("ir")); r = Prop.of(o.optJSONObject("r"));
        }
        @Override public void addTo(Path out, float f, Path tmp) {
            float[] c = p != null ? p.get(f) : new float[]{0, 0};
            int n = Math.max(3, Math.round(pt != null ? pt.get(f)[0] : 5));
            float outer = or != null ? or.get(f)[0] : 10, inner = ir != null ? ir.get(f)[0] : outer / 2;
            double rot = Math.toRadians((r != null ? r.get(f)[0] : 0) - 90);
            int pts = sy == 1 ? n * 2 : n;
            for (int i = 0; i < pts; i++) {
                double ang = rot + i * 2 * Math.PI / pts;
                float rad = sy == 1 && (i % 2 == 1) ? inner : outer;
                float x = c[0] + (float) (Math.cos(ang) * rad), y = c[1] + (float) (Math.sin(ang) * rad);
                if (i == 0) out.moveTo(x, y); else out.lineTo(x, y);
            }
            out.close();
        }
    }

    static final class Fill extends Shape {
        final Prop c, o;
        final boolean evenOdd;
        Fill(JSONObject j) { c = Prop.of(j.optJSONObject("c")); o = Prop.of(j.optJSONObject("o")); evenOdd = j.optInt("r", 1) == 2; }
    }

    static final class Stroke extends Shape {
        final Prop c, o, w;
        final int lc, lj;
        final float ml;
        final List<Prop> dashes = new ArrayList<>();
        Prop dashOffset;
        Stroke(JSONObject j) {
            c = Prop.of(j.optJSONObject("c")); o = Prop.of(j.optJSONObject("o")); w = Prop.of(j.optJSONObject("w"));
            lc = j.optInt("lc", 2); lj = j.optInt("lj", 2); ml = (float) j.optDouble("ml", 4);
            JSONArray d = j.optJSONArray("d");
            if (d != null) for (int i = 0; i < d.length(); i++) {
                JSONObject e = d.optJSONObject(i);
                if (e == null) continue;
                Prop v = Prop.of(e.optJSONObject("v"));
                if ("o".equals(e.optString("n"))) dashOffset = v; else if (v != null) dashes.add(v);
            }
        }
    }

    static final class GradFill extends Shape {
        final boolean stroke;
        final int type, count;
        final Prop s, e, o, g, w;
        final int lc, lj;
        GradFill(JSONObject j, boolean stroke) {
            this.stroke = stroke;
            type = j.optInt("t", 1);
            s = Prop.of(j.optJSONObject("s")); e = Prop.of(j.optJSONObject("e"));
            o = Prop.of(j.optJSONObject("o"));
            JSONObject go = j.optJSONObject("g");
            count = go != null ? go.optInt("p", 0) : 0;
            g = go != null ? Prop.of(go.optJSONObject("k")) : null;
            w = Prop.of(j.optJSONObject("w"));
            lc = j.optInt("lc", 2); lj = j.optInt("lj", 2);
        }
    }

    static final class Trim extends Shape {
        final Prop s, e, o;
        Trim(JSONObject j) { s = Prop.of(j.optJSONObject("s")); e = Prop.of(j.optJSONObject("e")); o = Prop.of(j.optJSONObject("o")); }
    }

    // ---- animated values -------------------------------------------------------------------

    static final class Kf {
        float t;
        float[] s, e, to, ti;
        float[] ox, oy, ix, iy;
        boolean hold;
    }

    /** An animatable number or vector. */
    static final class Prop {
        float[] v;
        Kf[] kfs;

        static Prop of(JSONObject o) {
            if (o == null) return null;
            Object k = o.opt("k");
            if (k == null) return null;
            Prop p = new Prop();
            if (k instanceof JSONArray && ((JSONArray) k).length() > 0 && ((JSONArray) k).opt(0) instanceof JSONObject) {
                JSONArray a = (JSONArray) k;
                List<Kf> l = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject ko = a.optJSONObject(i);
                    if (ko == null) continue;
                    Kf f = new Kf();
                    f.t = (float) ko.optDouble("t", 0);
                    f.s = nums(ko.opt("s"));
                    f.e = nums(ko.opt("e"));
                    f.hold = ko.optInt("h", 0) == 1;
                    JSONObject oe = ko.optJSONObject("o"), ie = ko.optJSONObject("i");
                    if (oe != null) { f.ox = nums(oe.opt("x")); f.oy = nums(oe.opt("y")); }
                    if (ie != null) { f.ix = nums(ie.opt("x")); f.iy = nums(ie.opt("y")); }
                    f.to = nums(ko.opt("to"));
                    f.ti = nums(ko.opt("ti"));
                    l.add(f);
                }
                // newer files leave out "e": it is the next keyframe's "s"
                for (int i = 0; i < l.size(); i++) {
                    Kf f = l.get(i);
                    if (f.e == null && i + 1 < l.size()) f.e = l.get(i + 1).s;
                    if (f.s == null && i > 0) f.s = l.get(i - 1).e;
                }
                if (l.isEmpty() || l.get(0).s == null) return null;
                p.kfs = l.toArray(new Kf[0]);
            } else {
                p.v = nums(k);
                if (p.v == null) return null;
            }
            return p;
        }

        float[] get(float f) {
            if (kfs == null) return v;
            Kf first = kfs[0];
            if (kfs.length == 1 || f <= first.t) return first.s;
            for (int i = 0; i < kfs.length - 1; i++) {
                Kf a = kfs[i], b = kfs[i + 1];
                if (f >= b.t) continue;
                if (a.hold || a.e == null) return a.s;
                float span = b.t - a.t;
                float x = span <= 0 ? 1 : (f - a.t) / span;
                int n = Math.min(a.s.length, a.e.length);
                float[] out = new float[n];
                boolean spatial = n >= 2 && a.to != null && a.ti != null && (nz(a.to) || nz(a.ti));
                for (int d = 0; d < n; d++) {
                    float pr = ease(a, x, d);
                    out[d] = a.s[d] + (a.e[d] - a.s[d]) * pr;
                }
                if (spatial) { // curved motion path
                    float pr = ease(a, x, 0);
                    for (int d = 0; d < Math.min(2, n); d++) {
                        float p0 = a.s[d], p3 = a.e[d], p1 = p0 + a.to[d], p2 = p3 + a.ti[d];
                        float u = 1 - pr;
                        out[d] = u * u * u * p0 + 3 * u * u * pr * p1 + 3 * u * pr * pr * p2 + pr * pr * pr * p3;
                    }
                }
                return out;
            }
            Kf last = kfs[kfs.length - 1];
            if (last.s != null) return last.s;
            Kf prev = kfs[kfs.length - 2];
            return prev.e != null ? prev.e : prev.s;
        }
    }

    static boolean nz(float[] a) { for (float x : a) if (x != 0) return true; return false; }

    static float ease(Kf k, float x, int d) {
        if (k.ox == null || k.ix == null) return x;
        float x1 = pick(k.ox, d), y1 = pick(k.oy, d), x2 = pick(k.ix, d), y2 = pick(k.iy, d);
        return bezier(x1, y1, x2, y2, x);
    }

    static float pick(float[] a, int d) { return a == null || a.length == 0 ? 0 : a[Math.min(d, a.length - 1)]; }

    /** CSS-style cubic-bezier(x1,y1,x2,y2) at x. */
    static float bezier(float x1, float y1, float x2, float y2, float x) {
        if (x <= 0) return 0;
        if (x >= 1) return 1;
        x1 = clamp01(x1); x2 = clamp01(x2);
        float lo = 0, hi = 1, t = x;
        for (int i = 0; i < 20; i++) {
            float cx = bz(x1, x2, t) - x;
            if (Math.abs(cx) < 1e-4f) break;
            if (cx > 0) hi = t; else lo = t;
            t = (lo + hi) / 2;
        }
        return bz(y1, y2, t);
    }

    static float bz(float p1, float p2, float t) {
        float u = 1 - t;
        return 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t;
    }

    /** A bezier path value: vertices with in/out tangents (relative), open or closed. */
    static final class PathData {
        float[] v, in, out;
        boolean closed;

        static PathData of(Object o) {
            if (o instanceof JSONArray && ((JSONArray) o).length() > 0) o = ((JSONArray) o).opt(0);
            if (!(o instanceof JSONObject)) return null;
            JSONObject j = (JSONObject) o;
            PathData p = new PathData();
            p.closed = j.optBoolean("c", false);
            p.v = flat(j.optJSONArray("v"));
            p.in = flat(j.optJSONArray("i"));
            p.out = flat(j.optJSONArray("o"));
            if (p.v == null) return null;
            if (p.in == null || p.in.length != p.v.length) p.in = new float[p.v.length];
            if (p.out == null || p.out.length != p.v.length) p.out = new float[p.v.length];
            return p;
        }

        void addTo(Path path) {
            int n = v.length / 2;
            if (n == 0) return;
            path.moveTo(v[0], v[1]);
            for (int i = 1; i < n; i++) seg(path, i - 1, i);
            if (closed) { seg(path, n - 1, 0); path.close(); }
        }

        private void seg(Path p, int a, int b) {
            p.cubicTo(v[2 * a] + out[2 * a], v[2 * a + 1] + out[2 * a + 1],
                    v[2 * b] + in[2 * b], v[2 * b + 1] + in[2 * b + 1], v[2 * b], v[2 * b + 1]);
        }

        static PathData lerp(PathData a, PathData b, float t) {
            if (b == null || a.v.length != b.v.length) return a;
            PathData o = new PathData();
            o.closed = a.closed;
            o.v = mix(a.v, b.v, t); o.in = mix(a.in, b.in, t); o.out = mix(a.out, b.out, t);
            return o;
        }

        static float[] mix(float[] a, float[] b, float t) {
            float[] o = new float[a.length];
            for (int i = 0; i < a.length; i++) o[i] = a[i] + (b[i] - a[i]) * t;
            return o;
        }
    }

    static final class PathKf { float t; PathData s, e; float ox, oy, ix, iy; boolean eased, hold; }

    static final class PathProp {
        PathData v;
        PathKf[] kfs;

        static PathProp of(JSONObject o) {
            if (o == null) return null;
            Object k = o.opt("k");
            PathProp p = new PathProp();
            if (k instanceof JSONArray && ((JSONArray) k).length() > 0 && ((JSONArray) k).optJSONObject(0) != null
                    && ((JSONArray) k).optJSONObject(0).has("t")) {
                JSONArray a = (JSONArray) k;
                List<PathKf> l = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject ko = a.optJSONObject(i);
                    if (ko == null) continue;
                    PathKf f = new PathKf();
                    f.t = (float) ko.optDouble("t", 0);
                    f.s = PathData.of(ko.opt("s"));
                    f.e = PathData.of(ko.opt("e"));
                    f.hold = ko.optInt("h", 0) == 1;
                    JSONObject oe = ko.optJSONObject("o"), ie = ko.optJSONObject("i");
                    if (oe != null && ie != null) {
                        f.eased = true;
                        f.ox = pick(nums(oe.opt("x")), 0); f.oy = pick(nums(oe.opt("y")), 0);
                        f.ix = pick(nums(ie.opt("x")), 0); f.iy = pick(nums(ie.opt("y")), 0);
                    }
                    l.add(f);
                }
                for (int i = 0; i < l.size(); i++) {
                    PathKf f = l.get(i);
                    if (f.e == null && i + 1 < l.size()) f.e = l.get(i + 1).s;
                    if (f.s == null && i > 0) f.s = l.get(i - 1).e;
                }
                if (l.isEmpty() || l.get(0).s == null) return null;
                p.kfs = l.toArray(new PathKf[0]);
            } else {
                p.v = PathData.of(k);
                if (p.v == null) return null;
            }
            return p;
        }

        PathData get(float f) {
            if (kfs == null) return v;
            if (kfs.length == 1 || f <= kfs[0].t) return kfs[0].s;
            for (int i = 0; i < kfs.length - 1; i++) {
                PathKf a = kfs[i], b = kfs[i + 1];
                if (f >= b.t) continue;
                if (a.hold || a.e == null) return a.s;
                float span = b.t - a.t;
                float x = span <= 0 ? 1 : (f - a.t) / span;
                if (a.eased) x = bezier(a.ox, a.oy, a.ix, a.iy, x);
                return PathData.lerp(a.s, a.e, x);
            }
            PathKf last = kfs[kfs.length - 1];
            return last.s != null ? last.s : kfs[kfs.length - 2].e;
        }
    }

    // =========================================================================================
    // Rendering
    // =========================================================================================

    private final Matrix tmpM = new Matrix();
    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint layerP = new Paint();
    private final Paint matteP = new Paint();

    private void drawLayers(Canvas c, List<Layer> ls, float frame) {
        for (int i = ls.size() - 1; i >= 0; i--) {
            Layer l = ls.get(i);
            if (l.td != 0 || l.hidden) continue; // mattes are drawn with the layer that uses them
            if (frame < l.ip || frame >= l.op) continue;
            if (l.matte != null && l.tt > 0) {
                int sc = c.saveLayer(0, 0, w, h, null, Canvas.ALL_SAVE_FLAG);
                drawLayer(c, l, frame);
                matteP.setXfermode(new PorterDuffXfermode(l.tt == 2 || l.tt == 4 ? PorterDuff.Mode.DST_OUT : PorterDuff.Mode.DST_IN));
                c.saveLayer(0, 0, w, h, matteP, Canvas.ALL_SAVE_FLAG);
                if (frame >= l.matte.ip && frame < l.matte.op) drawLayer(c, l.matte, frame);
                c.restoreToCount(sc);
            } else {
                drawLayer(c, l, frame);
            }
        }
    }

    private Matrix layerMatrix(Layer l, float frame) {
        Matrix m = new Matrix();
        List<Layer> chain = new ArrayList<>();
        for (Layer p = l; p != null && chain.size() < 32; p = p.parent) chain.add(p);
        for (int i = chain.size() - 1; i >= 0; i--) {
            Layer p = chain.get(i);
            p.ks.apply(m, frame - p.st);
        }
        return m;
    }

    private void drawLayer(Canvas c, Layer l, float frame) {
        float lf = frame - l.st;
        float alpha = l.ks.opacity(lf);
        if (alpha <= 0) return;
        Matrix m = layerMatrix(l, frame);
        int sc = c.save();
        c.concat(m);
        if (!l.masks.isEmpty()) applyMasks(c, l, lf);
        boolean layered = alpha < 0.999f && (l.ty == 0 || l.ty == 4);
        if (layered) {
            layerP.setAlpha(Math.round(alpha * 255));
            c.saveLayer(null, layerP, Canvas.ALL_SAVE_FLAG);
            alpha = 1f;
        }
        switch (l.ty) {
            case 4:
                drawShapes(c, l.shapes, lf, alpha);
                break;
            case 1:
                fillP.reset();
                fillP.setAntiAlias(true);
                fillP.setColor(l.solidColor);
                fillP.setAlpha(Math.round(alpha * 255));
                c.drawRect(0, 0, l.sw, l.sh, fillP);
                break;
            case 0: {
                Comp comp = assets.get(l.refId);
                if (comp == null) break;
                float inner = l.tm != null ? l.tm.get(lf)[0] * fr : lf / (l.sr == 0 ? 1 : l.sr);
                if (l.pw > 0 && l.ph > 0) c.clipRect(0, 0, l.pw, l.ph);
                drawLayers(c, comp.layers, inner);
                break;
            }
            default: // null layers, images, text: nothing to draw
        }
        c.restoreToCount(sc);
    }

    private void applyMasks(Canvas c, Layer l, float f) {
        Path add = null;
        for (Mask mk : l.masks) {
            if (mk.pt == null || "n".equals(mk.mode)) continue;
            PathData pd = mk.pt.get(f);
            if (pd == null) continue;
            Path p = new Path();
            pd.addTo(p);
            if (mk.inv) p.setFillType(Path.FillType.INVERSE_WINDING);
            switch (mk.mode) {
                case "s": c.clipPath(p, Region.Op.DIFFERENCE); break;
                case "i": c.clipPath(p, Region.Op.INTERSECT); break;
                default: if (add == null) add = new Path(); add.addPath(p);
            }
        }
        if (add != null) c.clipPath(add);
    }

    /** One piece of geometry with its position in the group's item list. */
    private static final class Piece { Path path; Piece(Path p) { path = p; } }

    /**
     * Lottie rules: items earlier in a group are drawn on top; a fill or stroke paints all the
     * geometry listed before it in its group (including inside sub-groups); trim paths cut the
     * geometry before it.
     */
    private void drawShapes(Canvas c, List<Shape> items, float f, float alpha) {
        for (int i = items.size() - 1; i >= 0; i--) {
            Shape s = items.get(i);
            if (s instanceof Group) {
                Group g = (Group) s;
                int sc = c.save();
                float ga = alpha;
                if (g.tr != null) {
                    tmpM.reset();
                    g.tr.t.apply(tmpM, f);
                    c.concat(tmpM);
                    ga *= g.tr.t.opacity(f);
                }
                if (ga > 0) drawShapes(c, g.it, f, ga);
                c.restoreToCount(sc);
            } else if (s instanceof Fill || s instanceof Stroke || s instanceof GradFill) {
                Path p = collect(items, i, f);
                if (p != null) paint(c, s, p, f, alpha);
            }
        }
    }

    /** Geometry of items[0..upto) in this group's space, with trims applied. */
    private Path collect(List<Shape> items, int upto, float f) {
        List<Piece> pieces = new ArrayList<>();
        gather(items, upto, f, new Matrix(), pieces);
        if (pieces.isEmpty()) return null;
        Path out = new Path();
        for (Piece pc : pieces) out.addPath(pc.path);
        return out;
    }

    private void gather(List<Shape> items, int upto, float f, Matrix m, List<Piece> out) {
        for (int i = 0; i < upto; i++) {
            Shape s = items.get(i);
            if (s instanceof Geometry) {
                Path p = new Path();
                ((Geometry) s).addTo(p, f, null);
                if (!m.isIdentity()) p.transform(m);
                out.add(new Piece(p));
            } else if (s instanceof Group) {
                Group g = (Group) s;
                Matrix gm = new Matrix(m);
                if (g.tr != null) g.tr.t.apply(gm, f);
                List<Piece> sub = new ArrayList<>();
                gather(g.it, g.it.size(), f, gm, sub);
                out.addAll(sub);
            } else if (s instanceof Trim) {
                trim((Trim) s, f, out);
            }
        }
    }

    private void trim(Trim t, float f, List<Piece> pieces) {
        float st = t.s != null ? t.s.get(f)[0] / 100f : 0, en = t.e != null ? t.e.get(f)[0] / 100f : 1;
        float off = t.o != null ? (t.o.get(f)[0] % 360) / 360f : 0;
        if (st > en) { float x = st; st = en; en = x; }
        if (st <= 0 && en >= 1) return;
        for (Piece pc : pieces) {
            Path res = new Path();
            PathMeasure pm = new PathMeasure(pc.path, false);
            do {
                float len = pm.getLength();
                if (len <= 0) continue;
                float a = (st + off) * len, b = (en + off) * len;
                segment(pm, len, a, b, res);
            } while (pm.nextContour());
            pc.path = res;
        }
    }

    private static void segment(PathMeasure pm, float len, float a, float b, Path out) {
        // wrap the [a,b] window around the contour
        while (a >= len) { a -= len; b -= len; }
        while (a < 0) { a += len; b += len; }
        if (b <= len) { pm.getSegment(a, b, out, true); return; }
        pm.getSegment(a, len, out, true);
        pm.getSegment(0, Math.min(len, b - len), out, true);
    }

    private void paint(Canvas c, Shape s, Path p, float f, float alpha) {
        fillP.reset();
        fillP.setAntiAlias(true);
        if (s instanceof Fill) {
            Fill fl = (Fill) s;
            fillP.setStyle(Paint.Style.FILL);
            fillP.setColor(color(fl.c, f));
            fillP.setAlpha(Math.round(255 * alpha * opacity(fl.o, f) * (Color_alpha(fillP.getColor()))));
            p.setFillType(fl.evenOdd ? Path.FillType.EVEN_ODD : Path.FillType.WINDING);
        } else if (s instanceof Stroke) {
            Stroke st = (Stroke) s;
            float sw = st.w != null ? st.w.get(f)[0] : 1;
            if (sw <= 0) return;
            fillP.setStyle(Paint.Style.STROKE);
            fillP.setStrokeWidth(sw);
            fillP.setStrokeCap(st.lc == 1 ? Paint.Cap.BUTT : st.lc == 3 ? Paint.Cap.SQUARE : Paint.Cap.ROUND);
            fillP.setStrokeJoin(st.lj == 1 ? Paint.Join.MITER : st.lj == 3 ? Paint.Join.BEVEL : Paint.Join.ROUND);
            fillP.setStrokeMiter(st.ml);
            fillP.setColor(color(st.c, f));
            fillP.setAlpha(Math.round(255 * alpha * opacity(st.o, f) * Color_alpha(fillP.getColor())));
            if (!st.dashes.isEmpty()) {
                float[] iv = new float[st.dashes.size() % 2 == 0 ? st.dashes.size() : st.dashes.size() * 2];
                for (int i = 0; i < iv.length; i++) iv[i] = Math.max(0.1f, st.dashes.get(i % st.dashes.size()).get(f)[0]);
                fillP.setPathEffect(new DashPathEffect(iv, st.dashOffset != null ? st.dashOffset.get(f)[0] : 0));
            }
        } else {
            GradFill g = (GradFill) s;
            float[] a = g.s != null ? g.s.get(f) : new float[]{0, 0};
            float[] b = g.e != null ? g.e.get(f) : new float[]{100, 0};
            float[] raw = g.g != null ? g.g.get(f) : null;
            if (raw == null || g.count <= 0 || raw.length < g.count * 4) return;
            int n = g.count;
            int[] cols = new int[n];
            float[] pos = new float[n];
            for (int i = 0; i < n; i++) {
                pos[i] = clamp01(raw[i * 4]);
                cols[i] = argb(1f, raw[i * 4 + 1], raw[i * 4 + 2], raw[i * 4 + 3]);
            }
            int extra = (raw.length - n * 4) / 2; // optional opacity stops
            if (extra > 0) for (int i = 0; i < n; i++) {
                float op = opacityAt(raw, n * 4, extra, pos[i]);
                cols[i] = (cols[i] & 0x00FFFFFF) | (Math.round(op * 255) << 24);
            }
            for (int i = 1; i < n; i++) if (pos[i] < pos[i - 1]) pos[i] = pos[i - 1];
            Shader sh;
            if (g.type == 2) {
                float r = (float) Math.hypot(b[0] - a[0], b[1] - a[1]);
                sh = new RadialGradient(a[0], a[1], Math.max(0.01f, r), cols, pos, Shader.TileMode.CLAMP);
            } else {
                sh = new LinearGradient(a[0], a[1], b[0], b[1], cols, pos, Shader.TileMode.CLAMP);
            }
            fillP.setShader(sh);
            fillP.setAlpha(Math.round(255 * alpha * opacity(g.o, f)));
            if (g.stroke) {
                fillP.setStyle(Paint.Style.STROKE);
                fillP.setStrokeWidth(g.w != null ? g.w.get(f)[0] : 1);
                fillP.setStrokeCap(g.lc == 1 ? Paint.Cap.BUTT : g.lc == 3 ? Paint.Cap.SQUARE : Paint.Cap.ROUND);
                fillP.setStrokeJoin(g.lj == 1 ? Paint.Join.MITER : g.lj == 3 ? Paint.Join.BEVEL : Paint.Join.ROUND);
            } else {
                fillP.setStyle(Paint.Style.FILL);
            }
        }
        c.drawPath(p, fillP);
    }

    private static float opacityAt(float[] raw, int start, int count, float at) {
        float prevPos = raw[start], prevOp = raw[start + 1];
        if (at <= prevPos) return clamp01(prevOp);
        for (int i = 1; i < count; i++) {
            float pp = raw[start + i * 2], po = raw[start + i * 2 + 1];
            if (at <= pp) {
                float t = pp == prevPos ? 0 : (at - prevPos) / (pp - prevPos);
                return clamp01(prevOp + (po - prevOp) * t);
            }
            prevPos = pp; prevOp = po;
        }
        return clamp01(prevOp);
    }

    private static float Color_alpha(int c) { return ((c >>> 24) & 0xff) / 255f; }

    private static float opacity(Prop o, float f) { return o != null ? clamp01(o.get(f)[0] / 100f) : 1f; }

    private static int color(Prop c, float f) {
        if (c == null) return 0xFF000000;
        float[] v = c.get(f);
        if (v == null || v.length < 3) return 0xFF000000;
        float a = v.length > 3 ? v[3] : 1f;
        return argb(a, v[0], v[1], v[2]);
    }

    private static int argb(float a, float r, float g, float b) {
        boolean bytes = r > 1 || g > 1 || b > 1; // very old exports use 0..255
        float k = bytes ? 1f : 255f;
        if (a > 1) a = a / 255f;
        return (Math.round(clamp01(a) * 255) << 24) | (clampB(r * k) << 16) | (clampB(g * k) << 8) | clampB(b * k);
    }

    private static int clampB(float v) { return Math.max(0, Math.min(255, Math.round(v))); }
    static float clamp01(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

    private static int parseHex(String s) {
        try { return 0xFF000000 | Integer.parseInt(s.replace("#", "").substring(0, 6), 16); } catch (Exception e) { return 0xFF000000; }
    }

    // ---- JSON helpers ------------------------------------------------------------------------

    static float[] nums(Object o) {
        if (o == null || o == JSONObject.NULL) return null;
        if (o instanceof Number) return new float[]{((Number) o).floatValue()};
        if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            float[] out = new float[a.length()];
            for (int i = 0; i < a.length(); i++) {
                Object x = a.opt(i);
                if (x instanceof Number) out[i] = ((Number) x).floatValue();
                else if (x instanceof JSONArray && ((JSONArray) x).length() > 0) out[i] = (float) ((JSONArray) x).optDouble(0, 0);
                else return out.length > 0 && i == 0 ? null : out;
            }
            return out;
        }
        return null;
    }

    static float[] flat(JSONArray a) {
        if (a == null) return null;
        float[] out = new float[a.length() * 2];
        for (int i = 0; i < a.length(); i++) {
            JSONArray p = a.optJSONArray(i);
            if (p == null) return null;
            out[2 * i] = (float) p.optDouble(0, 0);
            out[2 * i + 1] = (float) p.optDouble(1, 0);
        }
        return out;
    }
}
