import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Draws the app's logo, greetings in the five languages the app knows best falling into a sieve, and writes it as:
 * - app/src/main/res/drawable/ic_launcher_foreground.xml, ic_launcher_monochrome.xml and ic_launcher_background.xml
 *   (the adaptive launcher icon, 108 x 108 with the art inside the 72-unit circle a launcher may crop to);
 * - app/src/main/res/drawable/ic_stat_sieve.xml (the notification icon: the sieve alone, 24 x 24);
 * - docs/logo.svg (the README's logo: the launcher icon's visible 72 x 72 square, rounded).
 *
 * Words are drawn from Literata (res/font/literata.ttf, SIL OFL) as outlines, so nothing depends on a font at run time.
 *
 * Usage, from android/: java tools/BuildLogo.java [preview.png]
 */
public class BuildLogo {
    static final Color BG_TOP = new Color(0x2B6577), BG_BOTTOM = new Color(0x143542);
    static final Color SIEVE = new Color(0xE4EEF0), WORD = Color.WHITE, CAUGHT = new Color(0xEBC547), INSIDE = new Color(0x0B2630);

    /** One filled shape. A colourOnly layer (the bowl's shadowed inside) is left out of the one-colour icons and of the gaps. */
    record Layer(String name, Shape shape, Color color, double alpha, boolean colourOnly) {
        Layer(String name, Shape shape, Color color, double alpha) { this(name, shape, color, alpha, false); }
    }

    static Font literata;
    static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    public static void main(String[] args) throws Exception {
        literata = Font.createFont(Font.TRUETYPE_FONT, new File("app/src/main/res/font/literata.ttf"));
        List<Layer> icon = icon();
        String res = "app/src/main/res/drawable/";
        write(res + "ic_launcher_foreground.xml", vector(icon, 108, 108, false,
            "VocabSieve Mobile mark: greetings falling into a sieve; the gold word is the one it catches. Made by tools/BuildLogo.java."));
        write(res + "ic_launcher_monochrome.xml", vector(icon, 108, 108, true,
            "VocabSieve Mobile mark, one colour for themed icons. Made by tools/BuildLogo.java."));
        write(res + "ic_launcher_background.xml", background());
        List<Layer> stat = notificationIcon();
        write(res + "ic_stat_sieve.xml", vector(stat, 24, 24, true,
            "The sieve alone, for notifications. Made by tools/BuildLogo.java."));
        write("../docs/logo.svg", svg(icon));
        if (args.length > 0) preview(icon, stat, args[0]);
    }

    // ---------------------------------------------------------------- the scene

    static List<Layer> icon() {
        List<Layer> layers = new ArrayList<>();
        double cx = 48, cy = 60, rx = 24.5, ry = 8;
        Sieve s = new Sieve(cx, cy, rx, ry, 21, 2.4, 1.0, 10, 3, true);
        layers.add(new Layer("inside", s.opening(), INSIDE, 0.45, true));
        layers.add(new Layer("rim-back", s.rimBack(), SIEVE, 1));
        // Farther words are smaller and fainter; the gold one has dropped into the sieve.
        layers.add(new Layer("Ciao", word("Ciao", 4.6, 60.0, 28.4, 8, 0.2), WORD, 0.5));
        layers.add(new Layer("Hola", word("Hola", 5.1, 39.5, 33.2, -7, 0.24), WORD, 0.64));
        layers.add(new Layer("Привет", word("Привет", 5.7, 59.5, 41.7, 5, 0.28), WORD, 0.8));
        layers.add(new Layer("Bonjour", word("Bonjour", 6.3, 44.5, 50.2, -3, 0.32), WORD, 0.94));
        // whatever of it is below the rim is inside the bowl, out of sight
        Area caught = new Area(word("Hallo", 9.6, 48.0, 65.2, -2, 0.5));
        Area visible = s.opening();
        visible.add(new Area(new Rectangle2D.Double(0, 0, 108, cy)));
        caught.intersect(visible);
        layers.add(new Layer("Hallo", caught, CAUGHT, 1));
        layers.add(new Layer("bowl", s.bowl(), SIEVE, 1));
        layers.add(new Layer("rim-front", s.rimFront(), SIEVE, 1));
        layers.add(new Layer("handle", s.handle(), SIEVE, 1));
        return knockOut(layers, 0.85);
    }

    static List<Layer> notificationIcon() {
        List<Layer> layers = new ArrayList<>();
        Sieve s = new Sieve(9.8, 10.0, 8.6, 3.0, 9.0, 1.6, 1.2, 5, 1, false);
        layers.add(new Layer("bowl", s.bowl(), SIEVE, 1));
        layers.add(new Layer("rim", s.ring(), SIEVE, 1));
        layers.add(new Layer("handle", s.handle(), SIEVE, 1));
        return knockOut(layers, 0.6);
    }

    /** A word's outline, centred on cx, its baseline at y, turned by deg degrees and thickened by bold. */
    static Shape word(String text, double capSize, double cx, double y, double deg, double bold) {
        // capSize is the height of a capital; Literata's caps are about 0.7 em.
        Font f = literata.deriveFont((float) (capSize / 0.7));
        GlyphVector gv = f.createGlyphVector(FRC, text);
        double w = gv.getLogicalBounds().getWidth();
        Shape outline = gv.getOutline();
        Area a = new Area(outline);
        if (bold > 0) a.add(new Area(new BasicStroke((float) bold, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(outline)));
        AffineTransform t = new AffineTransform();
        t.translate(cx, y);
        t.rotate(Math.toRadians(deg));
        t.translate(-w / 2, 0);
        return t.createTransformedShape(a);
    }

    /**
     * A wire sieve seen from slightly above: an elliptic rim, a mesh bowl and a long handle on the right. The bowl is half
     * an ellipsoid, depth deep, drawn in true perspective: the rim's ry / rx is the sine of the angle it is seen from.
     */
    record Sieve(double cx, double cy, double rx, double ry, double depth, double rimW, double wireW, int meridians, int parallels,
                 boolean ear) {
        double sin() { return ry / rx; }

        double cos() { return Math.sqrt(1 - sin() * sin()); }

        Area ring() {
            Area a = new Area(new Ellipse2D.Double(cx - rx, cy - ry, 2 * rx, 2 * ry));
            a.subtract(opening());
            return a;
        }

        /** The open top, inside the rim. */
        Area opening() {
            double ix = rx - rimW, iy = ry - rimW * 0.62;
            return new Area(new Ellipse2D.Double(cx - ix, cy - iy, 2 * ix, 2 * iy));
        }

        Shape rimBack() {
            Area a = ring();
            a.intersect(new Area(new Rectangle2D.Double(cx - rx - 1, cy - ry - 1, 2 * rx + 2, ry + 1)));
            return a;
        }

        Shape rimFront() {
            Area a = ring();
            a.intersect(new Area(new Rectangle2D.Double(cx - rx - 1, cy, 2 * rx + 2, ry + 1)));
            return a;
        }

        /** A point on a bowl of radius r: t runs from the rim (0) to the bottom (1), a from the right (0) round the front to the left (pi). */
        Point2D at(double r, double t, double a) {
            double s = Math.sqrt(Math.max(0, 1 - t * t));
            return new Point2D.Double(cx + r * s * Math.cos(a), cy + depth * t * cos() + r * s * Math.sin(a) * sin());
        }

        /** The bowl's lower edge, left to right: for each x, the lowest point of the rings it passes through. */
        Path2D silhouette(double r) {
            Path2D p = new Path2D.Double();
            int nx = 120, nt = 600;
            for (int i = 0; i <= nx; i++) {
                double x = cx - r + 2 * r * i / nx, low = cy;
                for (int k = 0; k <= nt; k++) {
                    double t = k / (double) nt, rr = r * Math.sqrt(1 - t * t), dx = rr == 0 ? 2 : (x - cx) / rr;
                    if (Math.abs(dx) <= 1) low = Math.max(low, cy + depth * t * cos() + rr * sin() * Math.sqrt(1 - dx * dx));
                }
                if (i == 0) p.moveTo(x, low); else p.lineTo(x, low);
            }
            return p;
        }

        Path2D polyline(double r, double t0, double t1, double a0, double a1, int steps) {
            Path2D p = new Path2D.Double();
            for (int k = 0; k <= steps; k++) {
                Point2D q = at(r, t0 + (t1 - t0) * k / steps, a0 + (a1 - a0) * k / steps);
                if (k == 0) p.moveTo(q.getX(), q.getY()); else p.lineTo(q.getX(), q.getY());
            }
            return p;
        }

        Shape bowl() {
            double r = rx - rimW * 0.3;
            Path2D edge = silhouette(r);
            Path2D closed = (Path2D) edge.clone();
            closed.closePath();
            Area inside = new Area(closed);
            BasicStroke wire = new BasicStroke((float) wireW, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND);
            Area wires = new Area();
            for (int k = 1; k < meridians; k++) {
                double a = Math.PI * k / meridians;
                wires.add(new Area(wire.createStrokedShape(polyline(r, 0, 1, a, a, 48))));
            }
            for (int j = 1; j <= parallels; j++) {
                double t = j / (parallels + 1.0);
                wires.add(new Area(wire.createStrokedShape(polyline(r, t, t, 0, Math.PI, 64))));
            }
            wires.intersect(inside);
            // nothing shows through the opening: that is where the words fall
            wires.subtract(opening());
            wires.add(new Area(new BasicStroke((float) (wireW * 1.5), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(edge)));
            return wires;
        }

        Shape handle() {
            double w = rimW * 1.15;
            double x0 = cx + rx - rimW * 0.5, y0 = cy - 0.2;
            double x1 = cx + rx + rx * 0.4, y1 = cy - rx * 0.22;
            Path2D bar = new Path2D.Double();
            bar.moveTo(x0, y0);
            bar.lineTo(x1, y1);
            Area a = new Area(new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(bar));
            double er = w * 0.95;
            a.add(new Area(new Ellipse2D.Double(x1 - er, y1 - er, 2 * er, 2 * er)));
            double hr = er * 0.45;
            a.subtract(new Area(new Ellipse2D.Double(x1 - hr, y1 - hr, 2 * hr, 2 * hr)));
            if (ear) {
                // the small hook on the other side that rests on a pot's edge
                double ex = cx - rx + rimW * 0.4;
                Path2D hook = new Path2D.Double();
                hook.moveTo(ex, cy - 0.1);
                hook.lineTo(ex - rx * 0.09, cy - rx * 0.06);
                a.add(new Area(new BasicStroke((float) (w * 0.9), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(hook)));
            }
            return a;
        }
    }

    /** Each layer cuts a gap of `gap` around itself out of the layers under it, so they stay apart in one colour too. */
    static List<Layer> knockOut(List<Layer> layers, double gap) {
        List<Area> areas = new ArrayList<>();
        for (Layer l : layers) areas.add(new Area(l.shape()));
        for (int i = 1; i < layers.size(); i++) {
            if (layers.get(i).colourOnly()) continue;
            Area cut = new Area(areas.get(i));
            cut.add(new Area(new BasicStroke((float) (2 * gap), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(layers.get(i).shape())));
            for (int j = 0; j < i; j++) if (!layers.get(j).colourOnly()) areas.get(j).subtract(cut);
        }
        List<Layer> out = new ArrayList<>();
        for (int i = 0; i < layers.size(); i++) out.add(new Layer(layers.get(i).name(), areas.get(i), layers.get(i).color(), layers.get(i).alpha(), layers.get(i).colourOnly()));
        return out;
    }

    // ---------------------------------------------------------------- output

    static String f(double v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.equals("-0") ? "0" : s;
    }

    /**
     * The shape as closed polygons: curves are flattened, then each outline is thinned to the points that matter
     * (Douglas-Peucker, within TOLERANCE), and specks are dropped. Coordinates are in hundredths of a unit, written as
     * one absolute move and relative lines, which keeps the files small.
     */
    static final double FLATNESS = 0.01, TOLERANCE = 0.03, SPECK = 0.05;

    /** The outlines that get written, in hundredths of a unit. */
    static List<List<long[]>> outlines(Shape s) {
        List<List<long[]>> out = new ArrayList<>();
        for (List<double[]> poly : polygons(s)) {
            List<double[]> pts = simplifyClosed(poly);
            if (pts.size() < 3 || Math.abs(area(pts)) < SPECK) continue;
            List<long[]> o = new ArrayList<>();
            for (double[] p : pts) o.add(new long[]{Math.round(p[0] * 100), Math.round(p[1] * 100)});
            out.add(o);
        }
        return out;
    }

    /** What the written path draws, for the preview. */
    static Path2D written(Shape s) {
        Path2D p = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        for (List<long[]> o : outlines(s)) {
            for (int i = 0; i < o.size(); i++) {
                if (i == 0) p.moveTo(o.get(i)[0] / 100.0, o.get(i)[1] / 100.0);
                else p.lineTo(o.get(i)[0] / 100.0, o.get(i)[1] / 100.0);
            }
            p.closePath();
        }
        return p;
    }

    static String pathData(Shape s) {
        StringBuilder b = new StringBuilder();
        for (List<long[]> pts : outlines(s)) {
            long px = 0, py = 0;
            for (int i = 0; i < pts.size(); i++) {
                long x = pts.get(i)[0], y = pts.get(i)[1];
                if (i == 0) b.append('M').append(f(x / 100.0)).append(',').append(f(y / 100.0)).append('l');
                else if (x != px || y != py) b.append(i == 1 ? "" : " ").append(f((x - px) / 100.0)).append(',').append(f((y - py) / 100.0));
                px = x;
                py = y;
            }
            b.append('z');
        }
        return b.toString();
    }

    static List<List<double[]>> polygons(Shape s) {
        List<List<double[]>> out = new ArrayList<>();
        List<double[]> cur = null;
        double[] c = new double[6];
        for (PathIterator it = s.getPathIterator(null, FLATNESS); !it.isDone(); it.next()) {
            switch (it.currentSegment(c)) {
                case PathIterator.SEG_MOVETO -> {
                    cur = new ArrayList<>();
                    out.add(cur);
                    cur.add(new double[]{c[0], c[1]});
                }
                case PathIterator.SEG_LINETO -> cur.add(new double[]{c[0], c[1]});
                default -> { }
            }
        }
        return out;
    }

    static double area(List<double[]> p) {
        double a = 0;
        for (int i = 0; i < p.size(); i++) {
            double[] u = p.get(i), v = p.get((i + 1) % p.size());
            a += u[0] * v[1] - v[0] * u[1];
        }
        return a / 2;
    }

    static List<double[]> simplifyClosed(List<double[]> p) {
        if (p.size() > 1 && Arrays.equals(p.get(0), p.get(p.size() - 1))) p = p.subList(0, p.size() - 1);
        if (p.size() < 4) return p;
        // split at the point farthest from the first, and thin both halves
        int far = 0;
        double best = -1;
        for (int i = 1; i < p.size(); i++) {
            double d = Point2D.distanceSq(p.get(0)[0], p.get(0)[1], p.get(i)[0], p.get(i)[1]);
            if (d > best) { best = d; far = i; }
        }
        List<double[]> a = new ArrayList<>(p.subList(0, far + 1));
        List<double[]> b = new ArrayList<>(p.subList(far, p.size()));
        b.add(p.get(0));
        List<double[]> out = new ArrayList<>(douglasPeucker(a));
        List<double[]> second = douglasPeucker(b);
        out.addAll(second.subList(1, second.size() - 1));
        return out;
    }

    static List<double[]> douglasPeucker(List<double[]> p) {
        if (p.size() < 3) return p;
        double[] a = p.get(0), z = p.get(p.size() - 1);
        int idx = -1;
        double best = TOLERANCE;
        for (int i = 1; i < p.size() - 1; i++) {
            double d = Line2D.ptSegDist(a[0], a[1], z[0], z[1], p.get(i)[0], p.get(i)[1]);
            if (d > best) { best = d; idx = i; }
        }
        if (idx < 0) return List.of(a, z);
        List<double[]> left = douglasPeucker(p.subList(0, idx + 1));
        List<double[]> right = douglasPeucker(p.subList(idx, p.size()));
        List<double[]> out = new ArrayList<>(left.subList(0, left.size() - 1));
        out.addAll(right);
        return out;
    }

    static String argb(Color c, double alpha) {
        return String.format("#%02X%02X%02X%02X", (int) Math.round(alpha * 255), c.getRed(), c.getGreen(), c.getBlue());
    }

    static String vector(List<Layer> layers, int dp, int viewport, boolean mono, String comment) {
        StringBuilder b = new StringBuilder();
        b.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!-- ").append(comment).append(" -->\n");
        b.append("<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n");
        b.append("    android:width=\"").append(dp).append("dp\"\n    android:height=\"").append(dp).append("dp\"\n");
        b.append("    android:viewportWidth=\"").append(viewport).append("\"\n    android:viewportHeight=\"").append(viewport).append("\">\n");
        for (Layer l : layers) {
            if (mono && l.colourOnly()) continue;
            if (l.shape() instanceof Area a && a.isEmpty()) continue;
            Color c = mono ? Color.BLACK : l.color();
            b.append("    <!-- ").append(l.name()).append(" -->\n");
            b.append("    <path android:fillColor=\"").append(argb(c, l.alpha())).append("\" android:fillType=\"evenOdd\"\n");
            b.append("        android:pathData=\"").append(pathData(l.shape())).append("\" />\n");
        }
        b.append("</vector>\n");
        return b.toString();
    }

    static String background() {
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <!-- The launcher icon's background: Ink teal, lighter at the top. Made by tools/BuildLogo.java. -->
            <vector xmlns:android="http://schemas.android.com/apk/res/android"
                xmlns:aapt="http://schemas.android.com/aapt"
                android:width="108dp"
                android:height="108dp"
                android:viewportWidth="108"
                android:viewportHeight="108">
                <path android:pathData="M0,0h108v108h-108z">
                    <aapt:attr name="android:fillColor">
                        <gradient
                            android:type="linear"
                            android:startX="30" android:startY="0"
                            android:endX="78" android:endY="108"
                            android:startColor="%s"
                            android:endColor="%s" />
                    </aapt:attr>
                </path>
            </vector>
            """.formatted(argb(BG_TOP, 1), argb(BG_BOTTOM, 1));
    }

    static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    /** The launcher icon as a launcher shows it: the middle 72 x 72, with rounded corners. */
    static String svg(List<Layer> layers) {
        StringBuilder b = new StringBuilder();
        b.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"18 18 72 72\" width=\"288\" height=\"288\" role=\"img\" ");
        b.append("aria-label=\"VocabSieve Mobile: the greetings Hola, Ciao, Привет, Bonjour and Hallo falling into a sieve\">\n");
        b.append("  <defs><linearGradient id=\"bg\" gradientUnits=\"userSpaceOnUse\" x1=\"30\" y1=\"0\" x2=\"78\" y2=\"108\">");
        b.append("<stop offset=\"0\" stop-color=\"").append(hex(BG_TOP)).append("\"/><stop offset=\"1\" stop-color=\"").append(hex(BG_BOTTOM)).append("\"/>");
        b.append("</linearGradient></defs>\n");
        b.append("  <rect x=\"18\" y=\"18\" width=\"72\" height=\"72\" rx=\"17\" fill=\"url(#bg)\"/>\n");
        for (Layer l : layers) {
            if (l.shape() instanceof Area a && a.isEmpty()) continue;
            b.append("  <path fill=\"").append(hex(l.color())).append('"');
            if (l.alpha() < 1) b.append(" fill-opacity=\"").append(f(l.alpha())).append('"');
            b.append(" fill-rule=\"evenodd\" d=\"").append(pathData(l.shape())).append("\"/>\n");
        }
        b.append("</svg>\n");
        return b.toString();
    }

    static void write(String path, String text) throws Exception {
        Files.writeString(Path.of(path), text, StandardCharsets.UTF_8);
        System.out.println(path + "  " + text.length() + " chars");
    }

    // ---------------------------------------------------------------- preview sheet

    static void paint(Graphics2D g, List<Layer> layers, boolean mono, Color monoColor) {
        for (Layer l : layers) {
            if (mono && l.colourOnly()) continue;
            Color c = mono ? monoColor : l.color();
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(l.alpha() * 255)));
            g.fill(written(l.shape()));
        }
    }

    static BufferedImage iconImage(List<Layer> layers, int px, String mask, boolean mono) {
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        double s = px / 72.0;
        g.scale(s, s);
        g.translate(-18, -18);
        Shape clip = mask.equals("circle") ? new Ellipse2D.Double(18, 18, 72, 72) : new RoundRectangle2D.Double(18, 18, 72, 72, 34, 34);
        g.setClip(clip);
        if (mono) {
            g.setColor(new Color(0xDCE6E8));
            g.fill(clip);
            paint(g, layers, true, new Color(0x264B57));
        } else {
            g.setPaint(new GradientPaint(30, 0, BG_TOP, 78, 108, BG_BOTTOM));
            g.fill(clip);
            paint(g, layers, false, null);
        }
        g.dispose();
        return img;
    }

    static void preview(List<Layer> icon, List<Layer> stat, String out) throws Exception {
        BufferedImage sheet = new BufferedImage(1240, 620, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(new Color(0xF2F2F2));
        g.fillRect(0, 0, 620, 620);
        g.setColor(new Color(0x202124));
        g.fillRect(620, 0, 620, 620);
        g.drawImage(iconImage(icon, 432, "circle", false), 20, 20, null);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(iconImage(icon, 144, "squircle", false), 470, 20, null);
        g.drawImage(iconImage(icon, 144, "circle", true), 470, 180, null);
        int x = 20;
        for (int px : new int[]{48, 72, 96, 144}) {
            g.drawImage(iconImage(icon, px, "circle", false), x, 470, null);
            g.drawImage(iconImage(icon, px, "circle", false), 640 + x, 470, null);
            x += px + 16;
        }
        // notification icon at 24, 48 and 96 px, white on dark
        int nx = 640;
        for (int px : new int[]{24, 48, 96}) {
            BufferedImage n = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
            Graphics2D ng = n.createGraphics();
            ng.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            ng.scale(px / 24.0, px / 24.0);
            paint(ng, stat, true, Color.WHITE);
            ng.dispose();
            g.drawImage(n, nx, 20, null);
            nx += px + 20;
        }
        g.drawImage(iconImage(icon, 300, "squircle", false), 900, 140, null);
        g.dispose();
        ImageIO.write(sheet, "png", new File(out));
        System.out.println("preview " + out);
    }
}
