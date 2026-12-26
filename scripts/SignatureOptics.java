import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;

import static java.lang.Math.*;

/**
 * Rebuild the two lossless wordmark textures after changing res/values/signature.xml.
 * From the repository root, with FFmpeg installed, run
 * java scripts/SignatureOptics.java android/app/src/main/res/drawable-nodpi
 * The Android build only needs the resulting WebP files.
 */
class SignatureOptics {
    static final int SCALE = 3, W = 328 * SCALE, H = 108 * SCALE;
    static final double RADIUS = 6.9 * SCALE; // half of GlassWordmark's StrokeWidth
    static final double[] distance = new double[W * H];
    static final double[] dx = new double[W * H], dy = new double[W * H];

    // Closest point on the union of all round-ended stroke segments.
    static void segment(double x1, double y1, double x2, double y2) {
        double a = x2 - x1, b = y2 - y1;
        if (a == 0 && b == 0) return;
        int xMin = max(0, (int) (min(x1, x2) - RADIUS - 1));
        int yMin = max(0, (int) (min(y1, y2) - RADIUS - 1));
        for (int y = yMin; y <= min(H - 1, max(y1, y2) + RADIUS + 1); y++) {
            for (int x = xMin; x <= min(W - 1, max(x1, x2) + RADIUS + 1); x++) {
                double u = x + .5 - x1, v = y + .5 - y1;
                double t = clamp((a * u + b * v) / (a * a + b * b));
                u -= a * t;
                v -= b * t;
                int i = y * W + x;
                double d = hypot(u, v) / RADIUS;
                if (d < distance[i]) {
                    distance[i] = d;
                    dx[i] = u / RADIUS;
                    dy[i] = v / RADIUS;
                }
            }
        }
    }

    static double stripe(double x, double width) { return exp(-x * x / (width * width)); }
    static double clamp(double x) { return min(1, max(0, x)); }
    static int channel(double x) { return (int) round(clamp(x) * 255); }

    static void shade(int i, BufferedImage light, BufferedImage normal) {
        double r = distance[i];
        if (r > 1.1) return;
        // Average across joins before storing the outward normal in RG and radius in B.
        double u = 0, v = 0, weight = 0;
        int px = i % W, py = i / W;
        for (int k = -7; k <= 7; k++) {
            for (int j = -7; j <= 7; j++) {
                if (px + j < 0 || px + j >= W || py + k < 0 || py + k >= H) continue;
                int q = i + j + k * W;
                if (distance[q] > 1.04) continue;
                double g = exp(-(k * k + j * j) / 18.);
                u += g * dx[q];
                v += g * dy[q];
                weight += g;
            }
        }
        if (weight <= 0) return;
        u /= weight;
        v /= weight;
        double factor = min(1.13, min(1, r) / max(.035, hypot(u, v)));
        u *= factor;
        v *= factor;
        normal.setRGB(px, py, channel(.5 + u * .5) << 16 | channel(.5 + v * .5) << 8 | channel(r));

        // Store neutral reflections separately so only the highlights get the HDR gain.
        double alpha = clamp(.5 + (1 - r) * RADIUS);
        if (alpha <= 0) return;
        double x = (double) px / SCALE, y = (double) py / SCALE;
        double key = (-u * .56 - v * .83) / max(.08, r), side = (u * .83 - v * .56) / max(.08, r);
        double sweep = sin(x * .061 + y * .052);
        double rim = stripe(r - .934, .069);
        double highlight = clamp(.58 + .58 * key + .32 * sweep);
        double glint = stripe(r - .74 - .068 * sweep, .075) * pow(max(0, key), 2);
        double caustic = stripe(r - .72 + .11 * sweep, .115) * pow(max(0, -key), 3);
        double streak = stripe(r - .45 + .19 * cos(x * .049 - y * .064), .125) * pow(abs(side), 5);
        double reflection = clamp(rim * (.40 + .90 * highlight) + glint * .91 + caustic * .81 + streak * .37);
        double shadow = .265 * stripe(r - .83, .19) + .075 * stripe(r - .57, .32) + .095 * max(0, -key) * r;
        double value = reflection - (1 - reflection) * shadow;
        light.setRGB(px, py, channel(alpha * abs(value)) << 24 | (value > 0 ? 0xffffff : 0));
    }

    static void write(BufferedImage bitmap, File file) throws Exception {
        var encoder = new ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-i", "pipe:0",
            "-c:v", "libwebp", "-lossless", "1", "-compression_level", "6", "-pix_fmt", "bgra",
            file.toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var stream = encoder.getOutputStream()) {
            ImageIO.write(bitmap, "png", stream);
        }
        if (encoder.waitFor() != 0) throw new IOException("Failed to encode " + file);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Specify the output directory");
        Arrays.fill(distance, 2);
        var strings = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse("android/app/src/main/res/values/signature.xml").getElementsByTagName("string");
        for (int i = 0; i < strings.getLength(); i++) {
            // Each pen stroke has one M followed by absolute cubic segments.
            var pts = Arrays.stream(strings.item(i).getTextContent().substring(1).split("[, C]+"))
                .mapToDouble(n -> Double.parseDouble(n) * SCALE).toArray();
            var path = new Path2D.Double();
            path.moveTo(pts[0], pts[1]);
            for (int p = 2; p < pts.length; p += 6) {
                path.curveTo(pts[p], pts[p + 1], pts[p + 2], pts[p + 3], pts[p + 4], pts[p + 5]);
            }
            double[] pt = new double[2];
            for (var it = path.getPathIterator(null, .022); !it.isDone(); it.next()) {
                double x = pt[0], y = pt[1];
                if (it.currentSegment(pt) != 0) segment(x, y, pt[0], pt[1]);
            }
        }
        var light = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        var normal = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < W * H; i++) shade(i, light, normal);
        write(light, new File(args[0], "opods_signature.webp"));
        write(normal, new File(args[0], "opods_normals.webp"));
    }
}
