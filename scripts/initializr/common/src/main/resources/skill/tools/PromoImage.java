/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.AttributedString;
import java.text.Bidi;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;

/// PromoImage -- composes store screenshots and promo art from real captures of
/// the app, framed in Codename One simulator skins, headless, with nothing but a JDK.
///
/// It is deterministic: the same inputs give the same pixels, so an agent can
/// change one knob (caption, layout, angle, colours), re-render and compare.
///
/// ```
/// java tools/PromoImage.java compose --screen shots/home.png --skin iPhoneX.skin \
///      --layout tilt --caption "Book a *ride* in seconds" --bg 0b1f4d,1f5eff \
///      --size apple-iphone --out store/1.png
/// java tools/PromoImage.java storyboard store/storyboard.json
/// java tools/PromoImage.java feature-graphic --icon common/icon.png --name Wayline \
///      --tagline "Rides you can count on" --screen shots/home.png --skin iPhoneX.skin --out fg.png
/// java tools/PromoImage.java contact-sheet store/out/*.png --out sheet.png
/// java tools/PromoImage.java search-preview store/out/1.png store/out/2.png store/out/3.png --out preview.png
/// java tools/PromoImage.java skin-info iPhoneX.skin
/// java tools/PromoImage.java sizes | layouts
/// ```
///
/// Skins are the simulator's own `.skin` files (a zip holding `skin.png`,
/// `skin_l.png` and `skin.properties` with the screen rectangle), so the frame
/// is the device the app was designed against. Make one for any phone, tablet,
/// foldable or watch with `java tools/SkinTool.java create out.skin --device <id>`;
/// the simulator caches the skins it downloads in `~/.codenameone`. `--skin none`
/// draws the screen with rounded corners and no device.
///
/// A landscape capture is framed in the skin's landscape image automatically.
/// For a foldable skin, the `fold-half` layout bends the open screen along the
/// hinge, and `fold-pair` shows the cover screen beside the open one (give the
/// cover capture as the second `--screen`).
///
/// Devices get a modern frame by default (`--frame modern`: a thin bezel, a metal
/// rim, side keys, an island or punch hole), sized from the skin's screen; `--frame
/// skin` draws the skin's own frame image, and foldables always do. `--texture`
/// lays a subtle overlay on the background gradient -- `grain`, `dots` (halftone),
/// `lines`, `grid` or `waves` (contour lines) -- at `--texture-opacity` (about 0.07
/// by default). In a storyboard both are `style` keys (`frame`, `texture`,
/// `textureOpacity`), and a texture runs across a panorama's seams.
///
/// Captions mark one highlighted word with asterisks (`Book a *ride*`); it is
/// drawn in `--accent`. Right-to-left text (Hebrew, Arabic) lays out correctly;
/// pass `--font` with a TTF that has the script's glyphs when the system has none.
///
/// Exit status: 0 on success, 1 when an output fails a check (size, alpha,
/// legibility -- warnings are printed either way), 2 for a bad command line.
public class PromoImage {

    // ------------------------------------------------------------------ sizes

    /// A named output size. Store slots match tools/StoreScreenshots.java.
    record Size(String name, int w, int h, String store, String type, String note) {
    }

    static final List<Size> SIZES = List.of(
            new Size("apple-iphone", 1290, 2796, "apple", "APP_IPHONE_67", "iPhone 6.7\"/6.9\", the required iPhone set"),
            new Size("apple-ipad", 2048, 2732, "apple", "APP_IPAD_PRO_3GEN_129", "iPad 12.9\"/13\", required if the app runs on iPad"),
            new Size("apple-ipad-landscape", 2732, 2048, "apple", "APP_IPAD_PRO_3GEN_129", "iPad 12.9\"/13\", landscape"),
            new Size("google-phone", 1080, 1920, "google", "phoneScreenshots", "Play phone, 2 to 8"),
            new Size("google-tablet-7", 1200, 1920, "google", "sevenInchScreenshots", "Play 7\" tablet"),
            new Size("google-tablet-10", 1600, 2560, "google", "tenInchScreenshots", "Play 10\" tablet"),
            new Size("google-tablet-10-landscape", 2560, 1600, "google", "tenInchScreenshots", "Play 10\" tablet, landscape"),
            new Size("google-feature", 1024, 500, "google", "featureGraphic", "Play feature graphic, required"),
            new Size("social", 1200, 630, "", "", "Link preview / social card"));

    static Size size(String spec) {
        for (Size s : SIZES) {
            if (s.name().equals(spec)) {
                return s;
            }
        }
        for (Size s : SIZES) {
            if (s.type().equals(spec)) {
                return s;
            }
        }
        String[] wh = spec.toLowerCase(Locale.ROOT).split("x");
        if (wh.length == 2 && wh[0].matches("\\d+") && wh[1].matches("\\d+")) {
            return new Size(spec, Integer.parseInt(wh[0]), Integer.parseInt(wh[1]), "", "", "custom");
        }
        throw new IllegalArgumentException("unknown size " + spec + " (see: sizes, or give WxH)");
    }

    static final List<String> LAYOUTS = List.of(
            "single      upright device, centred under the caption",
            "bleed       upright device, larger, running off the bottom edge",
            "tilt        device turned ~18 degrees toward the caption side",
            "perspective device in 3D, turned and leaning back",
            "duo         two screens, front and back, turned toward each other",
            "fan         three screens fanned out",
            "hero        one large device and a second, smaller one in front (phone + tablet works well)",
            "fold-half   foldable skin bent along its hinge (half-open posture)",
            "fold-pair   foldable open beside its cover screen (second --screen is the cover)",
            "screen      the capture alone, rounded, no device frame");

    // ------------------------------------------------------------------ main

    public static void main(String[] argv) throws Exception {
        System.setProperty("java.awt.headless", "true");
        if (argv.length == 0 || argv[0].equals("--help") || argv[0].equals("-h")) {
            usage(null);
        }
        List<String> args = new ArrayList<>(List.of(argv));
        String cmd = args.remove(0);
        int status;
        try {
            status = switch (cmd) {
                case "compose" -> compose(Opts.parse(args));
                case "storyboard" -> storyboard(args);
                case "feature-graphic" -> featureGraphic(Opts.parse(args));
                case "contact-sheet" -> contactSheet(args);
                case "search-preview" -> searchPreview(args);
                case "skin-info" -> skinInfo(args);
                case "sizes" -> {
                    for (Size s : SIZES) {
                        System.out.printf("%-17s %4dx%-4d %-6s %-21s %s%n", s.name(), s.w(), s.h(), s.store(), s.type(), s.note());
                    }
                    yield 0;
                }
                case "layouts" -> {
                    LAYOUTS.forEach(System.out::println);
                    yield 0;
                }
                default -> {
                    usage("unknown command " + cmd);
                    yield 2;
                }
            };
        } catch (IllegalArgumentException e) {
            System.err.println("error: " + e.getMessage());
            status = 2;
        } catch (ClassCastException | IndexOutOfBoundsException | NullPointerException e) {
            // A hand-edited storyboard or a damaged skin: say so instead of a stack trace.
            System.err.println("error: malformed input (" + e + "); check the storyboard JSON and the skins");
            status = 2;
        }
        System.exit(status);
    }

    static void usage(String error) {
        if (error != null) {
            System.err.println("error: " + error);
        }
        System.err.println(String.join("\n",
                "usage: java PromoImage.java <command> ...",
                "  compose --screen <png> [--screen <png>...] [--skin <file.skin|none>...] --out <png>",
                "          [--size NAME|WxH] [--layout NAME] [--caption TEXT] [--subcaption TEXT]",
                "          [--bg RRGGBB[,RRGGBB]] [--accent RRGGBB] [--fg RRGGBB] [--font file.ttf]",
                "          [--angle DEG] [--caption-pos top|bottom] [--panorama i/n] [--no-shadow] [--glow]",
                "          [--frame modern|skin] [--texture none|grain|dots|lines|grid|waves] [--texture-opacity 0..1]",
                "  storyboard <storyboard.json> [--locale TAG] [--only N]",
                "  feature-graphic --name TEXT [--tagline TEXT] [--icon png] [--screen png --skin f.skin]",
                "          [--bg ...] [--accent ...] [--font ...] --out <png>",
                "  contact-sheet <png>... --out <png> [--columns N]",
                "  search-preview <png>... --out <png>   (the first three, at search-result size)",
                "  skin-info <file.skin>   |   sizes   |   layouts"));
        System.exit(2);
    }

    // ------------------------------------------------------------------ options

    /// Every option a composition takes; the storyboard fills the same object.
    static final class Opts {
        List<String> screens = new ArrayList<>();
        List<String> skins = new ArrayList<>();
        String out;
        String size = "apple-iphone";
        String layout = "single";
        String caption = "";
        String subcaption = "";
        String bg = "0b1f4d,1f5eff";
        String accent = null;
        String fg = null;
        String font = null;
        String name = "";
        String tagline = "";
        String icon = null;
        String captionPos = "top";
        double angle = Double.NaN;
        int panoramaIndex = 0;
        int panoramaCount = 1;
        boolean shadow = true;
        boolean glow = false;
        String frame = "modern";
        String texture = "none";
        double textureOpacity = Double.NaN;
        Path base = Paths.get(".");

        static Opts parse(List<String> args) {
            Opts o = new Opts();
            for (int i = 0; i < args.size(); i++) {
                String a = args.get(i);
                switch (a) {
                    case "--screen" -> o.screens.add(val(args, ++i, a));
                    case "--skin" -> o.skins.add(val(args, ++i, a));
                    case "--out" -> o.out = val(args, ++i, a);
                    case "--size" -> o.size = val(args, ++i, a);
                    case "--layout" -> o.layout = val(args, ++i, a);
                    case "--caption" -> o.caption = val(args, ++i, a);
                    case "--subcaption" -> o.subcaption = val(args, ++i, a);
                    case "--bg" -> o.bg = val(args, ++i, a);
                    case "--accent" -> o.accent = val(args, ++i, a);
                    case "--frame" -> o.frame = val(args, ++i, a);
                    case "--texture" -> o.texture = val(args, ++i, a);
                    case "--texture-opacity" -> o.textureOpacity = Double.parseDouble(val(args, ++i, a));
                    case "--fg" -> o.fg = val(args, ++i, a);
                    case "--font" -> o.font = val(args, ++i, a);
                    case "--name" -> o.name = val(args, ++i, a);
                    case "--tagline" -> o.tagline = val(args, ++i, a);
                    case "--icon" -> o.icon = val(args, ++i, a);
                    case "--caption-pos" -> o.captionPos = val(args, ++i, a);
                    case "--angle" -> o.angle = Double.parseDouble(val(args, ++i, a));
                    case "--panorama" -> {
                        String[] p = val(args, ++i, a).split("/");
                        if (p.length != 2) {
                            throw new IllegalArgumentException("--panorama is i/n, e.g. 2/5");
                        }
                        o.panoramaIndex = Integer.parseInt(p[0]) - 1;
                        o.panoramaCount = Integer.parseInt(p[1]);
                    }
                    case "--no-shadow" -> o.shadow = false;
                    case "--glow" -> o.glow = true;
                    default -> throw new IllegalArgumentException("unknown option " + a);
                }
            }
            return o;
        }

        Path path(String p) {
            Path q = Paths.get(p);
            return q.isAbsolute() ? q : base.resolve(q);
        }
    }

    static String val(List<String> args, int i, String option) {
        if (i >= args.size()) {
            throw new IllegalArgumentException("missing value for " + option);
        }
        return args.get(i);
    }

    // ------------------------------------------------------------------ compose

    static int compose(Opts o) throws IOException {
        if (o.out == null) {
            throw new IllegalArgumentException("--out is required");
        }
        Result r = render(o);
        write(r.image, o.path(o.out));
        r.warnings.forEach(w -> System.err.println("warning: " + o.out + ": " + w));
        System.out.println("wrote " + o.out + " (" + r.image.getWidth() + "x" + r.image.getHeight() + ")");
        return r.failed ? 1 : 0;
    }

    /// One rendered image plus what the checks said about it.
    static final class Result {
        BufferedImage image;
        List<String> warnings = new ArrayList<>();
        boolean failed;
        float captionPx;
        double maxCoverage;
    }

    static Result render(Opts o) throws IOException {
        if (o.screens.isEmpty()) {
            throw new IllegalArgumentException("at least one --screen is required");
        }
        Size sz = size(o.size);
        int w = sz.w(), h = sz.h();
        Color[] bg = colours(o.bg);
        Color accent = o.accent != null ? colour(o.accent) : defaultAccent(bg);
        Color fg = o.fg != null ? colour(o.fg) : luminance(mix(bg)) > 0.6 ? new Color(0x111111) : Color.WHITE;
        Font font = font(o);
        Result r = new Result();

        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        hints(g);
        background(g, w, h, bg, accent, o.panoramaIndex, o.panoramaCount, o.glow);
        texture(img, o.texture, o.textureOpacity, w * Math.max(0, o.panoramaIndex));
        frameStyle = frameStyle(o.frame);

        // A side caption suits a landscape image of portrait devices. A landscape image of
        // a landscape screen (a tablet held sideways) loses half its width to a side caption,
        // so the caption goes on top as in a portrait image, only smaller.
        boolean landscapeImage = w > h;
        BufferedImage first = readImage(o.path(o.screens.get(0)));
        boolean landscape = landscapeImage && first.getWidth() <= first.getHeight();
        boolean bottom = "bottom".equals(o.captionPos);
        Text text = new Text(o.caption, o.subcaption, font, fg, accent);
        int margin = Math.round(Math.min(w, h) * 0.07f);
        int textBox = landscape ? Math.round(w * 0.40f) : w - 2 * margin;
        float capPx = Math.round(Math.min(w, h) * (landscape ? 0.075f : landscapeImage ? 0.066f : 0.082f));
        int textH = text.isEmpty() ? 0 : text.measure(g, textBox, capPx, landscape ? 4 : 3, r);
        r.captionPx = text.fittedPx;

        // The stage is the area the devices may use.
        int sx, sy, sw, sh;
        if (landscape) {
            sx = text.isEmpty() ? margin : margin + textBox + margin;
            sy = margin;
            sw = w - sx - margin;
            sh = h - 2 * margin;
            if (!text.isEmpty()) {
                text.draw(g, margin, (h - textH) / 2, textBox, false);
            }
        } else {
            int gap = text.isEmpty() ? margin : Math.round(margin * 0.7f);
            sx = margin;
            sw = w - 2 * margin;
            if (bottom) {
                sy = margin;
                sh = h - 2 * margin - textH - gap;
                if (!text.isEmpty()) {
                    text.draw(g, margin, h - margin - textH, textBox, true);
                }
            } else {
                sy = margin + textH + gap;
                sh = h - sy - margin;
                if (!text.isEmpty()) {
                    text.draw(g, margin, margin, textBox, true);
                }
            }
        }

        List<Device> devices = new ArrayList<>();
        for (int i = 0; i < o.screens.size(); i++) {
            String skin = o.skins.isEmpty() ? "none" : o.skins.get(Math.min(i, o.skins.size() - 1));
            BufferedImage shot = readImage(o.path(o.screens.get(i)));
            devices.add(Device.of(shot, skin.equals("none") ? null : Skin.load(o.path(skin))));
        }
        Stage stage = new Stage(g, w, h, sx, sy, sw, sh, o.shadow, bottom);
        boolean flip = isRtl(o.caption);
        double angle = Double.isNaN(o.angle) ? 18 : o.angle;
        switch (o.layout) {
            case "single" -> stage.place(devices.get(0), 0.5, 0.5, 1.0, 0, 0, 0, r);
            case "screen" -> stage.place(Device.of(devices.get(0).screen, null), 0.5, 0.5, 1.0, 0, 0, 0, r);
            case "bleed" -> stage.bleed(devices.get(0), r);
            case "tilt" -> stage.place(devices.get(0), 0.5, 0.5, 0.98, flip ? angle : -angle, 0, flip ? -3 : 3, r);
            case "perspective" -> stage.place(devices.get(0), 0.5, 0.52, 0.98, flip ? angle + 10 : -angle - 10, 12, 0, r);
            case "duo" -> {
                need(devices, 2, "duo");
                stage.place(devices.get(1), flip ? 0.30 : 0.70, 0.44, 0.80, flip ? -angle : angle, 0, 0, r);
                stage.place(devices.get(0), flip ? 0.66 : 0.34, 0.56, 0.86, flip ? angle : -angle, 0, 0, r);
            }
            case "fan" -> {
                need(devices, 3, "fan");
                stage.place(devices.get(1), 0.22, 0.56, 0.70, 0, 0, -10, r);
                stage.place(devices.get(2), 0.78, 0.56, 0.70, 0, 0, 10, r);
                stage.place(devices.get(0), 0.5, 0.48, 0.80, 0, 0, 0, r);
            }
            case "hero" -> {
                need(devices, 2, "hero");
                stage.place(devices.get(0), 0.5, 0.42, 0.95, 0, 0, 0, r);
                stage.place(devices.get(1), flip ? 0.22 : 0.78, 0.72, 0.55, flip ? 8 : -8, 0, 0, r);
            }
            case "fold-half" -> stage.foldHalf(devices.get(0), r);
            case "fold-pair" -> {
                Device open = devices.get(0);
                if (open.skin == null || !open.skin.foldable() || open.skin.cover == null) {
                    throw new IllegalArgumentException("fold-pair needs a foldable skin with a cover screen");
                }
                BufferedImage coverShot = devices.size() > 1 ? devices.get(1).screen : open.screen;
                Device cover = new Device(coverShot, open.skin, true);
                stage.place(open, flip ? 0.64 : 0.36, 0.46, 0.80, 0, 0, 0, r);
                stage.place(cover, flip ? 0.22 : 0.78, 0.62, 0.62, flip ? 6 : -6, 0, 0, r);
            }
            default -> throw new IllegalArgumentException("unknown layout " + o.layout + " (see: layouts)");
        }
        g.dispose();
        if (r.maxCoverage > 0 && r.maxCoverage < 0.18) {
            r.warnings.add(String.format(Locale.ROOT, "the screen covers %.0f%% of the image; make it larger",
                    r.maxCoverage * 100));
        }
        r.image = img;
        if (!text.isEmpty()) {
            checkLegibility(r, w, h);
        }
        return r;
    }

    static void need(List<Device> d, int n, String layout) {
        if (d.size() < n) {
            throw new IllegalArgumentException(layout + " needs " + n + " --screen values");
        }
    }

    /// App Store search results show the first screenshots side by side at about
    /// 200 px wide on a phone; a caption whose capitals are under ~9 px there is
    /// unreadable where most buyers decide.
    static void checkLegibility(Result r, int w, int h) {
        double searchWidth = w > h ? 400 : 200;
        double capAtSearch = r.captionPx * 0.72 * searchWidth / w;
        if (capAtSearch < 9) {
            r.warnings.add(String.format(Locale.ROOT,
                    "caption is %.1f px tall at search-result size (want >= 9): shorten it so it fits larger", capAtSearch));
        }
    }

    // ------------------------------------------------------------------ text

    /// Caption (with one `*highlighted*` word) and an optional smaller line under it.
    static final class Text {
        final String plain;
        final int hlStart, hlEnd;
        final String sub;
        final Font font;
        final Color fg, accent;
        float fittedPx;
        List<TextLayout> lines = new ArrayList<>();
        List<TextLayout> subLines = new ArrayList<>();

        Text(String caption, String sub, Font font, Color fg, Color accent) {
            int a = caption.indexOf('*');
            int b = a < 0 ? -1 : caption.indexOf('*', a + 1);
            if (a >= 0 && b > a) {
                plain = caption.substring(0, a) + caption.substring(a + 1, b) + caption.substring(b + 1);
                hlStart = a;
                hlEnd = b - 1;
            } else {
                plain = caption.replace("*", "");
                hlStart = hlEnd = -1;
            }
            this.sub = sub == null ? "" : sub;
            this.font = font;
            this.fg = fg;
            this.accent = accent;
        }

        boolean isEmpty() {
            return plain.isBlank() && sub.isBlank();
        }

        /// Fits the caption in at most maxLines at the largest size up to px; returns the block height.
        int measure(Graphics2D g, int width, float px, int maxLines, Result r) {
            int words = plain.isBlank() ? 0 : plain.trim().split("\\s+").length;
            if (words > 5) {
                r.warnings.add(words + " words in the caption; 2 to 5 read at a glance");
            }
            if (!plain.isBlank() && hlStart < 0) {
                r.warnings.add("no *highlighted* word in the caption");
            }
            FontRenderContext frc = g.getFontRenderContext();
            float size = px;
            while (true) {
                lines = layout(plain, size, frc, width, true);
                if (lines.size() <= maxLines || size < px * 0.45f) {
                    break;
                }
                size *= 0.92f;
            }
            if (lines.size() > maxLines) {
                r.warnings.add("caption needs " + lines.size() + " lines even at the smallest size; shorten it");
            }
            fittedPx = plain.isBlank() ? 0 : size;
            subLines = sub.isBlank() ? List.of() : layout(sub, size * 0.48f, frc, width, false);
            return Math.round(height());
        }

        float height() {
            float hgt = 0;
            for (TextLayout l : lines) {
                hgt += l.getAscent() + l.getDescent() + l.getLeading() * 0.2f;
            }
            if (!subLines.isEmpty()) {
                hgt += fittedPx * 0.25f;
                for (TextLayout l : subLines) {
                    hgt += l.getAscent() + l.getDescent() + l.getLeading();
                }
            }
            return hgt;
        }

        List<TextLayout> layout(String s, float size, FontRenderContext frc, int width, boolean main) {
            List<TextLayout> out = new ArrayList<>();
            if (s.isBlank()) {
                return out;
            }
            AttributedString as = new AttributedString(s);
            as.addAttribute(TextAttribute.FONT, font.deriveFont(main ? Font.BOLD : Font.PLAIN, size));
            as.addAttribute(TextAttribute.FOREGROUND, main ? fg : withAlpha(fg, 215));
            if (main && hlStart >= 0 && hlEnd > hlStart) {
                as.addAttribute(TextAttribute.FOREGROUND, accent, hlStart, hlEnd);
            }
            if (isRtl(s)) {
                as.addAttribute(TextAttribute.RUN_DIRECTION, TextAttribute.RUN_DIRECTION_RTL);
            }
            LineBreakMeasurer lbm = new LineBreakMeasurer(as.getIterator(), frc);
            while (lbm.getPosition() < s.length()) {
                out.add(lbm.nextLayout(width));
            }
            return out;
        }

        void draw(Graphics2D g, int x, int y, int width, boolean centred) {
            float yy = y;
            for (TextLayout l : lines) {
                yy += l.getAscent();
                float lx = centred ? x + (width - l.getAdvance()) / 2f
                        : l.isLeftToRight() ? x : x + width - l.getAdvance();
                l.draw(g, lx, yy);
                yy += l.getDescent() + l.getLeading() * 0.2f;
            }
            if (!subLines.isEmpty()) {
                yy += fittedPx * 0.25f;
                for (TextLayout l : subLines) {
                    yy += l.getAscent();
                    float lx = centred ? x + (width - l.getAdvance()) / 2f
                            : l.isLeftToRight() ? x : x + width - l.getAdvance();
                    l.draw(g, lx, yy);
                    yy += l.getDescent() + l.getLeading();
                }
            }
        }
    }

    static boolean isRtl(String s) {
        return s != null && !s.isEmpty() && Bidi.requiresBidi(s.toCharArray(), 0, s.length())
                && new Bidi(s, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).getBaseLevel() == 1;
    }

    static Font font(Opts o) throws IOException {
        if (o.font == null) {
            return new Font(Font.SANS_SERIF, Font.BOLD, 12);
        }
        try (InputStream in = Files.newInputStream(o.path(o.font))) {
            return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (java.awt.FontFormatException e) {
            throw new IllegalArgumentException("--font " + o.font + " is not a TrueType font");
        }
    }

    // ------------------------------------------------------------------ background

    static void background(Graphics2D g, int w, int h, Color[] bg, Color accent, int index, int count, boolean glow) {
        // A panorama is one background spanning `count` images side by side; this
        // image is slice `index`, so shapes cross the seams and the set reads as one strip.
        int total = w * Math.max(1, count);
        int off = w * Math.max(0, index);
        if (bg.length == 1) {
            g.setColor(bg[0]);
            g.fillRect(0, 0, w, h);
        } else {
            g.setPaint(new GradientPaint(-off, 0, bg[0], total - off, h, bg[1]));
            g.fillRect(0, 0, w, h);
        }
        if (count > 1 || glow) {
            // Soft discs of the accent colour, placed along the whole strip.
            int discs = Math.max(2, count + 1);
            for (int i = 0; i < discs; i++) {
                double cx = (i + 0.5) * total / discs - off;
                double cy = h * (i % 2 == 0 ? 0.78 : 0.22);
                float rad = (float) (Math.max(w, h) * 0.55);
                if (cx + rad < 0 || cx - rad > w) {
                    continue;
                }
                g.setPaint(new RadialGradientPaint(new Point2D.Double(cx, cy), rad, new float[] {0f, 1f},
                        new Color[] {withAlpha(accent, 70), withAlpha(accent, 0)}));
                g.fillRect(0, 0, w, h);
            }
        }
    }

    // ------------------------------------------------------------------ texture

    /// The texture names `style.texture` takes.
    static final List<String> TEXTURES = List.of("none", "grain", "dots", "lines", "grid", "waves");

    /// A subtle overlay on the background, light on dark and dark on light, drawn in
    /// strip coordinates (`off` is this slice's x in a panorama) so it runs across the
    /// seams. Deterministic: the same inputs give the same pixels.
    static void texture(BufferedImage img, String kind, double opacity, int off) {
        if (kind == null || kind.equals("none")) {
            return;
        }
        if (!TEXTURES.contains(kind)) {
            throw new IllegalArgumentException("unknown texture " + kind + "; use one of " + TEXTURES);
        }
        int w = img.getWidth(), h = img.getHeight();
        double base = Double.isNaN(opacity) ? switch (kind) {
            case "grain" -> 0.07;
            case "dots" -> 0.10;
            default -> 0.08;
        } : Math.max(0, Math.min(1, opacity));
        // Feature size scales with the image so a texture reads the same on every slot.
        double unit = Math.min(w, h) / 1000.0;
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                int c = px[i];
                double gx = x + off;
                double a; // signed: + lightens, - darkens
                switch (kind) {
                    case "grain" -> a = (hash((int) gx, y) - 0.5) * 2;
                    case "dots" -> {
                        double cell = 14 * unit;
                        double cx = (Math.floor(gx / cell) + 0.5) * cell, cy = (Math.floor(y / cell) + 0.5) * cell;
                        // Halftone: dots grow towards the bottom, where the devices stand.
                        double rad = cell * (0.12 + 0.22 * y / h);
                        double d = Math.hypot(gx - cx, y - cy);
                        a = Math.max(0, Math.min(1, rad - d + 0.5));
                    }
                    case "lines" -> {
                        double period = 9 * unit;
                        double t = ((gx + y) / period) % 1.0;
                        double dist = Math.min(t, 1 - t) * period;
                        a = Math.max(0, Math.min(1, Math.max(1, unit * 1.2) - dist)) * 0.8;
                    }
                    case "grid" -> {
                        double cell = 48 * unit, lw = Math.max(1, unit * 1.2);
                        double mx = gx % cell, my = y % cell;
                        a = (mx < lw || my < lw) ? 0.7 : 0;
                    }
                    default -> { // waves: contour lines of a smooth height field
                        double f = Math.sin(gx / (260 * unit)) + Math.sin(y / (190 * unit) + gx / (520 * unit))
                                + 0.6 * Math.sin((gx - y) / (140 * unit));
                        double t = (f * 4) % 1.0;
                        if (t < 0) {
                            t += 1;
                        }
                        a = Math.min(t, 1 - t) < 0.05 ? 0.8 : 0;
                    }
                }
                if (a == 0) {
                    continue;
                }
                int r = (c >> 16) & 255, gg = (c >> 8) & 255, b = c & 255;
                boolean dark = (r * 299 + gg * 587 + b * 114) / 1000 < 150;
                // Grain is signed noise; the patterns lighten a dark background, darken a light one.
                double k = a * base * (kind.equals("grain") || dark ? 1 : -1);
                double target = k >= 0 ? 255 : 0;
                double m = Math.abs(k);
                r = (int) Math.round(r + (target - r) * m);
                gg = (int) Math.round(gg + (target - gg) * m);
                b = (int) Math.round(b + (target - b) * m);
                px[i] = (c & 0xff000000) | (r << 16) | (gg << 8) | b;
            }
        }
        img.setRGB(0, 0, w, h, px, 0, w);
    }

    static String md5(Path p) throws IOException {
        try {
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("MD5").digest(Files.readAllBytes(p)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /// A stable value in [0,1) for a pixel, so grain never changes between renders.
    static double hash(int x, int y) {
        int n = x * 374761393 + y * 668265263;
        n = (n ^ (n >>> 13)) * 1274126177;
        n ^= n >>> 16;
        return (n & 0x7fffffff) / (double) 0x80000000L;
    }

    // ------------------------------------------------------------------ modern frame

    /// The frame style in use: `modern` draws a current device around the screen
    /// (thin bezel, metal rim, side keys, island or punch hole); `skin` uses the
    /// skin's own frame image. Foldables always use their skin.
    static String frameStyle = "modern";

    static String frameStyle(String s) {
        if (!s.equals("modern") && !s.equals("skin")) {
            throw new IllegalArgumentException("frame must be modern or skin, not " + s);
        }
        return s;
    }

    /// A current-generation phone or tablet around `screen`, sized from the screen so
    /// it suits any skin: a thin black bezel, a brushed metal rim with a light edge,
    /// side keys, and a Dynamic-Island-style pill (iOS) or a punch hole (Android).
    static BufferedImage modernFrame(BufferedImage screen, boolean ios) {
        int sw = screen.getWidth(), sh = screen.getHeight();
        int m = Math.min(sw, sh);
        boolean tablet = Math.max(sw, sh) / (double) m < 1.6;
        boolean portrait = sh >= sw;
        int bezel = Math.round(m * (tablet ? 0.035f : 0.026f));
        int rim = Math.max(3, Math.round(m * 0.011f));
        int keys = Math.max(2, Math.round(rim * 0.8f)); // how far the side keys stand out
        float screenR = m * (tablet ? 0.045f : 0.12f);
        float bodyR = screenR + bezel + rim;
        int bw = sw + 2 * (bezel + rim), bh = sh + 2 * (bezel + rim);
        int ox = keys, oy = keys;
        BufferedImage out = new BufferedImage(bw + 2 * keys, bh + 2 * keys, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        hints(g);
        Color metalHi = new Color(0xc9ccd2), metalMid = new Color(0x8a8f98), metalLo = new Color(0x4b4f57);
        // Side keys, on the long edges: power on one side, volume on the other.
        g.setPaint(new GradientPaint(0, 0, metalMid, 0, bh, metalLo));
        {
            int len = Math.round((portrait ? bh : bw) * 0.075f);
            int thick = keys + rim;
            float kr = thick;
            if (portrait) {
                g.fill(new RoundRectangle2D.Float(ox + bw - rim, oy + bh * 0.24f, thick, len * 1.3f, kr, kr));
                g.fill(new RoundRectangle2D.Float(0, oy + bh * 0.20f, thick, len, kr, kr));
                g.fill(new RoundRectangle2D.Float(0, oy + bh * 0.20f + len * 1.25f, thick, len, kr, kr));
            } else {
                g.fill(new RoundRectangle2D.Float(ox + bw * 0.24f, 0, len * 1.3f, thick, kr, kr));
                g.fill(new RoundRectangle2D.Float(ox + bw * 0.62f, 0, len, thick, kr, kr));
            }
        }
        // Rim: metal with a diagonal sheen, then a fine bright edge.
        RoundRectangle2D.Float body = new RoundRectangle2D.Float(ox, oy, bw, bh, bodyR * 2, bodyR * 2);
        g.setPaint(new java.awt.LinearGradientPaint(ox, oy, ox + bw, oy + bh, new float[] {0f, 0.35f, 0.5f, 0.7f, 1f},
                new Color[] {metalHi, metalMid, metalHi, metalMid, metalLo}));
        g.fill(body);
        g.setStroke(new java.awt.BasicStroke(Math.max(1f, rim * 0.18f)));
        g.setColor(new Color(255, 255, 255, 110));
        g.draw(new RoundRectangle2D.Float(ox + rim * 0.15f, oy + rim * 0.15f, bw - rim * 0.3f, bh - rim * 0.3f,
                (bodyR - rim * 0.15f) * 2, (bodyR - rim * 0.15f) * 2));
        // Bezel: near-black glass.
        float br = screenR + bezel;
        g.setColor(new Color(0x0a0b0d));
        g.fill(new RoundRectangle2D.Float(ox + rim, oy + rim, bw - 2 * rim, bh - 2 * rim, br * 2, br * 2));
        // Screen.
        int sx = ox + rim + bezel, sy = oy + rim + bezel;
        Graphics2D sg = (Graphics2D) g.create();
        sg.setClip(new RoundRectangle2D.Float(sx, sy, sw, sh, screenR * 2, screenR * 2));
        sg.drawImage(screen, sx, sy, null);
        // A faint sheen across the glass.
        sg.setPaint(new GradientPaint(sx, sy, new Color(255, 255, 255, 18), sx + sw * 0.6f, sy + sh * 0.45f,
                new Color(255, 255, 255, 0)));
        sg.fillRect(sx, sy, sw, sh);
        sg.dispose();
        // Camera, centred on the short top edge of a phone held upright.
        if (!tablet) {
            g.setColor(Color.BLACK);
            if (portrait) {
                if (ios) {
                    float iw = sw * 0.30f, ih = sw * 0.088f;
                    g.fill(new RoundRectangle2D.Float(sx + (sw - iw) / 2, sy + sw * 0.03f, iw, ih, ih, ih));
                } else {
                    float d = sw * 0.035f;
                    g.fill(new java.awt.geom.Ellipse2D.Float(sx + (sw - d) / 2, sy + sw * 0.035f, d, d));
                }
            } else {
                if (ios) {
                    float iw = sh * 0.30f, ih = sh * 0.088f;
                    g.fill(new RoundRectangle2D.Float(sx + sh * 0.03f, sy + (sh - iw) / 2, ih, iw, ih, ih));
                } else {
                    float d = sh * 0.035f;
                    g.fill(new java.awt.geom.Ellipse2D.Float(sx + sh * 0.035f, sy + (sh - d) / 2, d, d));
                }
            }
        }
        g.dispose();
        return out;
    }

    // ------------------------------------------------------------------ skins

    /// A simulator skin: the frame image, its screen rectangle, and (for a
    /// foldable) the hinge and the cover screen.
    record Skin(String name, BufferedImage portrait, BufferedImage landscape, int dx, int dy, int dw, int dh,
                boolean round, Properties props, BufferedImage cover, int[] coverRect, int[] hinge) {

        boolean foldable() {
            return "true".equals(props.getProperty("foldable"));
        }

        boolean foldVertical() {
            return !"horizontal".equals(props.getProperty("foldOrientation"));
        }

        static Skin load(Path file) throws IOException {
            if (!Files.isRegularFile(file)) {
                Path cached = Paths.get(System.getProperty("user.home"), ".codenameone", file.getFileName().toString());
                if (Files.isRegularFile(cached)) {
                    file = cached;
                } else {
                    throw new IllegalArgumentException("no skin at " + file
                            + " (make one: java tools/SkinTool.java create out.skin --device <id>)");
                }
            }
            Map<String, byte[]> entries = new LinkedHashMap<>();
            try (ZipInputStream z = new ZipInputStream(Files.newInputStream(file))) {
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    entries.put(e.getName(), z.readAllBytes());
                }
            }
            if (!entries.containsKey("skin.png") || !entries.containsKey("skin.properties")) {
                throw new IllegalArgumentException(file + " is not a Codename One skin (no skin.png/skin.properties)");
            }
            Properties p = new Properties();
            p.load(new ByteArrayInputStream(entries.get("skin.properties")));
            BufferedImage portraitRaw = ImageIO.read(new ByteArrayInputStream(entries.get("skin.png")));
            if (portraitRaw == null) {
                throw new IllegalArgumentException(file + ": skin.png is not a readable image");
            }
            BufferedImage portrait = argb(portraitRaw);
            BufferedImage land = entries.containsKey("skin_l.png")
                    ? argb(ImageIO.read(new ByteArrayInputStream(entries.get("skin_l.png")))) : null;
            BufferedImage cover = entries.containsKey("cover.png")
                    ? argb(ImageIO.read(new ByteArrayInputStream(entries.get("cover.png")))) : null;
            int[] coverRect = p.getProperty("coverPortraitScreenX") == null ? null : new int[] {
                    ip(p, "coverPortraitScreenX"), ip(p, "coverPortraitScreenY"),
                    ip(p, "coverPortraitScreenWidth"), ip(p, "coverPortraitScreenHeight")};
            int[] hinge = null;
            String hp = p.getProperty("hingePortrait");
            if (hp != null) {
                String[] s = hp.split(",");
                hinge = new int[] {Integer.parseInt(s[0].trim()), Integer.parseInt(s[1].trim()),
                        Integer.parseInt(s[2].trim()), Integer.parseInt(s[3].trim())};
            }
            return new Skin(file.getFileName().toString(), portrait, land, ip(p, "displayX"), ip(p, "displayY"),
                    ip(p, "displayWidth"), ip(p, "displayHeight"), "true".equals(p.getProperty("roundScreen")),
                    p, cover, coverRect, hinge);
        }
    }

    static int ip(Properties p, String key) {
        String v = p.getProperty(key);
        if (v == null) {
            throw new IllegalArgumentException("skin.properties has no " + key);
        }
        return Integer.parseInt(v.trim());
    }

    /// A screen in its frame, rendered upright at the skin's own resolution.
    record Device(BufferedImage screen, Skin skin, boolean useCover) {

        static Device of(BufferedImage screen, Skin skin) {
            return new Device(screen, skin, false);
        }

        /// Whether the capture goes in the landscape frame: its shape differs from the
        /// portrait frame's screen. A book-style foldable's "portrait" screen is wider
        /// than tall, so a wide capture fits it upright.
        boolean turned() {
            return skin != null && skin.landscape() != null
                    && (screen.getWidth() > screen.getHeight()) != (skin.dw() > skin.dh());
        }

        BufferedImage render() {
            if (skin == null) {
                int w = screen.getWidth(), h = screen.getHeight();
                BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = out.createGraphics();
                hints(g);
                float r = Math.min(w, h) * 0.07f;
                g.setClip(new RoundRectangle2D.Float(0, 0, w, h, r, r));
                g.drawImage(screen, 0, 0, null);
                g.dispose();
                return out;
            }
            if (!useCover && !skin.foldable() && "modern".equals(frameStyle)) {
                boolean t = turned();
                return modernFrame(cover(screen, t ? skin.dh() : skin.dw(), t ? skin.dw() : skin.dh()),
                        "ios".equals(skin.props().getProperty("platformName")));
            }
            BufferedImage frame;
            int x, y, w, h;
            if (useCover) {
                frame = skin.cover();
                x = skin.coverRect()[0];
                y = skin.coverRect()[1];
                w = skin.coverRect()[2];
                h = skin.coverRect()[3];
            } else if (turned()) {
                // skin_l.png is skin.png turned 90 degrees clockwise, so the
                // screen rectangle turns with it.
                frame = skin.landscape();
                x = skin.portrait().getHeight() - skin.dy() - skin.dh();
                y = skin.dx();
                w = skin.dh();
                h = skin.dw();
            } else {
                frame = skin.portrait();
                x = skin.dx();
                y = skin.dy();
                w = skin.dw();
                h = skin.dh();
            }
            BufferedImage out = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            hints(g);
            // The screen goes under the frame. Skins whose screen area is opaque
            // (painted glass) get the screen on top instead, clipped to the corners.
            boolean holed = (frame.getRGB(x + w / 2, y + h / 2) >>> 24) < 128;
            BufferedImage fitted = cover(screen, w, h);
            if (holed) {
                g.drawImage(fitted, x, y, null);
                g.drawImage(frame, 0, 0, null);
            } else {
                g.drawImage(frame, 0, 0, null);
                float r = skin.round() ? Math.min(w, h) * 0.09f : 0;
                g.setClip(new RoundRectangle2D.Float(x, y, w, h, r, r));
                g.drawImage(fitted, x, y, null);
            }
            g.dispose();
            return trimTransparent(out);
        }
    }

    /// The capture scaled to cover w x h, cropping the overflow evenly. A capture
    /// of another shape is never stretched; the warning says to re-capture.
    static BufferedImage cover(BufferedImage shot, int w, int h) {
        double ratio = (double) shot.getWidth() / shot.getHeight() / ((double) w / h);
        if (Math.abs(ratio - 1) > 0.03) {
            System.err.printf(Locale.ROOT, "warning: a %dx%d capture in a %dx%d screen is cropped %.0f%%;"
                    + " capture the app in this skin for a pixel-exact fit%n",
                    shot.getWidth(), shot.getHeight(), w, h, Math.abs(1 - Math.min(ratio, 1 / ratio)) * 100);
        }
        double scale = Math.max((double) w / shot.getWidth(), (double) h / shot.getHeight());
        int sw = (int) Math.round(shot.getWidth() * scale), sh = (int) Math.round(shot.getHeight() * scale);
        BufferedImage scaled = scaleDown(shot, sw, sh);
        return scaled.getSubimage((sw - w) / 2, (sh - h) / 2, w, h);
    }

    static int skinInfo(List<String> args) throws IOException {
        if (args.isEmpty()) {
            throw new IllegalArgumentException("skin-info <file.skin>");
        }
        Skin s = Skin.load(Paths.get(args.get(0)));
        System.out.println(s.name() + ": frame " + s.portrait().getWidth() + "x" + s.portrait().getHeight()
                + ", screen " + s.dw() + "x" + s.dh() + " at " + s.dx() + "," + s.dy()
                + (s.landscape() != null ? ", has landscape" : "")
                + (s.foldable() ? ", foldable (" + (s.foldVertical() ? "vertical" : "horizontal") + " hinge"
                + (s.cover() != null ? ", cover " + s.coverRect()[2] + "x" + s.coverRect()[3] : "") + ")" : ""));
        System.out.println("capture the app at " + s.dw() + "x" + s.dh() + " (portrait) or "
                + s.dh() + "x" + s.dw() + " (landscape) for a pixel-exact fit");
        return 0;
    }

    // ------------------------------------------------------------------ stage

    /// Places devices into the stage rectangle with 3D turns, shadows and clipping.
    static final class Stage {
        final Graphics2D g;
        final int w, h, sx, sy, sw, sh;
        final boolean shadow, captionBelow;

        Stage(Graphics2D g, int w, int h, int sx, int sy, int sw, int sh, boolean shadow, boolean captionBelow) {
            this.g = g;
            this.w = w;
            this.h = h;
            this.sx = sx;
            this.sy = sy;
            this.sw = sw;
            this.sh = sh;
            this.shadow = shadow;
            this.captionBelow = captionBelow;
        }

        /// Device centred at (fx, fy) of the stage, filling `fill` of it, turned
        /// `yaw` degrees about the vertical axis, `pitch` about the horizontal, `roll` in plane.
        void place(Device d, double fx, double fy, double fill, double yaw, double pitch, double roll, Result r) {
            BufferedImage dev = d.render();
            double scale = Math.min(sw * fill / dev.getWidth(), sh * fill / dev.getHeight());
            if (yaw != 0 || pitch != 0) {
                scale *= 1.05; // a turned device looks narrower; give it back some size
            }
            double cx = sx + sw * fx, cy = sy + sh * fy;
            Point2D.Double[] quad = project(dev.getWidth() * scale, dev.getHeight() * scale, yaw, pitch, roll, cx, cy);
            // Keep the whole device inside the image (bleed is the layout that crosses the edge).
            double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
            for (Point2D.Double p : quad) {
                minX = Math.min(minX, p.x);
                maxX = Math.max(maxX, p.x);
            }
            double pad = w * 0.03, shift = 0;
            if (maxX > w - pad) {
                shift = w - pad - maxX;
            }
            if (minX + shift < pad) {
                shift = pad - minX;
            }
            // And off the caption: the stage edge on the caption's side is a hard limit.
            double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (Point2D.Double p : quad) {
                minY = Math.min(minY, p.y);
                maxY = Math.max(maxY, p.y);
            }
            double shiftY = 0;
            if (!captionBelow && minY < sy) {
                shiftY = sy - minY;
            } else if (captionBelow && maxY > sy + sh) {
                shiftY = sy + sh - maxY;
            }
            for (Point2D.Double p : quad) {
                p.x += shift;
                p.y += shiftY;
            }
            draw(dev, quad);
            screenCoverage(d, dev, scale, r);
        }

        /// Upright, larger than the stage, cut off by the far edge.
        void bleed(Device d, Result r) {
            BufferedImage dev = d.render();
            // 30% larger than a full fit, but never wider than the image allows,
            // so the far end of the device leaves the frame.
            double fit = Math.min((double) sw / dev.getWidth(), (double) sh / dev.getHeight());
            double scale = Math.min(fit * 1.3, (w - sx * 0.6) / dev.getWidth());
            double dw = dev.getWidth() * scale, dh = dev.getHeight() * scale;
            double cx = sx + sw / 2.0;
            double top = captionBelow ? sy + sh - dh : sy;
            Point2D.Double[] quad = project(dw, dh, 0, 0, 0, cx, top + dh / 2);
            draw(dev, quad);
            screenCoverage(d, dev, scale, r);
        }

        /// A foldable bent along its hinge: each half turned toward the viewer.
        void foldHalf(Device d, Result r) {
            if (d.skin == null || !d.skin.foldable()) {
                throw new IllegalArgumentException("fold-half needs a foldable skin (SkinTool create --foldable or a foldable --device)");
            }
            BufferedImage dev = d.render();
            // The landscape frame is the portrait one turned 90 degrees, so the hinge turns too.
            boolean vertical = d.skin.foldVertical() != d.turned();
            int W = dev.getWidth(), H = dev.getHeight();
            BufferedImage a = vertical ? dev.getSubimage(0, 0, W / 2, H) : dev.getSubimage(0, 0, W, H / 2);
            BufferedImage b = vertical ? dev.getSubimage(W / 2, 0, W - W / 2, H) : dev.getSubimage(0, H / 2, W, H - H / 2);
            double scale = Math.min(sw * 0.95 / W, sh * 0.95 / H) * 1.06;
            double cx = sx + sw / 2.0, cy = sy + sh / 2.0;
            double bend = 28;
            if (vertical) {
                double hw = a.getWidth() * scale, hh = H * scale;
                Point2D.Double[] qa = projectAnchored(hw, hh, -bend, 0, cx, cy, true, true);
                Point2D.Double[] qb = projectAnchored(b.getWidth() * scale, hh, bend, 0, cx, cy, false, true);
                draw(a, qa);
                draw(b, qb);
            } else {
                double hw = W * scale, hh = a.getHeight() * scale;
                Point2D.Double[] qa = projectAnchored(hw, hh, 0, bend, cx, cy, true, false);
                Point2D.Double[] qb = projectAnchored(hw, b.getHeight() * scale, 0, -bend, cx, cy, false, false);
                draw(a, qa);
                draw(b, qb);
            }
            screenCoverage(d, dev, scale, r);
        }

        void draw(BufferedImage src, Point2D.Double[] quad) {
            if (shadow) {
                drawShadow(g, quad, w, h);
            }
            warp(g, src, quad);
        }

        /// The store guidelines want the app, not the frame: warn when the screen
        /// itself ends up small in the image.
        void screenCoverage(Device d, BufferedImage dev, double scale, Result r) {
            double screenArea = (double) d.screen.getWidth() * d.screen.getHeight();
            if (d.skin != null) {
                screenArea = (double) d.skin.dw() * d.skin.dh();
            }
            double frac = Math.min(1, screenArea / ((double) dev.getWidth() * dev.getHeight())) * scale * scale
                    * dev.getWidth() * dev.getHeight() / ((double) w * h);
            // The largest screen is what is judged: a hero's inset phone is small on purpose.
            r.maxCoverage = Math.max(r.maxCoverage, frac);
        }
    }

    /// Corners (TL, TR, BR, BL) of a w x h rectangle centred at (cx, cy) after
    /// a 3D turn, projected with a camera about 2.4 heights away.
    static Point2D.Double[] project(double w, double h, double yaw, double pitch, double roll, double cx, double cy) {
        double[][] pts = {{-w / 2, -h / 2}, {w / 2, -h / 2}, {w / 2, h / 2}, {-w / 2, h / 2}};
        return projectPoints(pts, yaw, pitch, roll, cx, cy, Math.max(w, h) * 2.4);
    }

    /// Like project, but the rectangle is hinged on one edge at (cx, cy): for a
    /// vertical hinge the left half ends at cx (first=true) or the right half starts there.
    static Point2D.Double[] projectAnchored(double w, double h, double yaw, double pitch, double cx, double cy,
                                            boolean first, boolean vertical) {
        double[][] pts;
        if (vertical) {
            pts = first ? new double[][] {{-w, -h / 2}, {0, -h / 2}, {0, h / 2}, {-w, h / 2}}
                    : new double[][] {{0, -h / 2}, {w, -h / 2}, {w, h / 2}, {0, h / 2}};
        } else {
            pts = first ? new double[][] {{-w / 2, -h}, {w / 2, -h}, {w / 2, 0}, {-w / 2, 0}}
                    : new double[][] {{-w / 2, 0}, {w / 2, 0}, {w / 2, h}, {-w / 2, h}};
        }
        return projectPoints(pts, yaw, pitch, 0, cx, cy, Math.max(w, h) * 3.0);
    }

    static Point2D.Double[] projectPoints(double[][] pts, double yaw, double pitch, double roll,
                                          double cx, double cy, double focal) {
        double ya = Math.toRadians(yaw), pa = Math.toRadians(pitch), ra = Math.toRadians(roll);
        Point2D.Double[] out = new Point2D.Double[pts.length];
        for (int i = 0; i < pts.length; i++) {
            double x = pts[i][0], y = pts[i][1], z = 0;
            // roll (in plane)
            double x1 = x * Math.cos(ra) - y * Math.sin(ra), y1 = x * Math.sin(ra) + y * Math.cos(ra);
            // yaw (about Y)
            double x2 = x1 * Math.cos(ya) + z * Math.sin(ya), z2 = -x1 * Math.sin(ya) + z * Math.cos(ya);
            // pitch (about X); positive leans the top away
            double y3 = y1 * Math.cos(pa) - z2 * Math.sin(pa), z3 = y1 * Math.sin(pa) + z2 * Math.cos(pa);
            double k = focal / (focal + z3);
            out[i] = new Point2D.Double(cx + x2 * k, cy + y3 * k);
        }
        return out;
    }

    // ------------------------------------------------------------------ warp

    /// Draws src mapped onto the quad (TL, TR, BR, BL) by inverse projective
    /// mapping with bilinear sampling, supersampled 2x for clean edges.
    static void warp(Graphics2D g, BufferedImage src, Point2D.Double[] q) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (Point2D.Double p : q) {
            minX = Math.min(minX, p.x);
            minY = Math.min(minY, p.y);
            maxX = Math.max(maxX, p.x);
            maxY = Math.max(maxY, p.y);
        }
        int ss = 2;
        int bx = (int) Math.floor(minX), by = (int) Math.floor(minY);
        int bw = (int) Math.ceil(maxX) - bx + 1, bh = (int) Math.ceil(maxY) - by + 1;
        if (bw <= 1 || bh <= 1) {
            return;
        }
        // Upright and unscaled-by-perspective: let Java2D do it (faster, same result).
        boolean axisAligned = Math.abs(q[0].y - q[1].y) < 0.01 && Math.abs(q[0].x - q[3].x) < 0.01
                && Math.abs(q[1].x - q[2].x) < 0.01 && Math.abs(q[3].y - q[2].y) < 0.01;
        if (axisAligned) {
            BufferedImage scaled = scaleDown(src, (int) Math.round(q[1].x - q[0].x), (int) Math.round(q[3].y - q[0].y));
            g.drawImage(scaled, (int) Math.round(q[0].x), (int) Math.round(q[0].y), null);
            return;
        }
        // Sample from a source no more than ~2x the target, so bilinear does not alias.
        double targetW = Math.max(q[0].distance(q[1]), q[3].distance(q[2])) * ss;
        BufferedImage s = src;
        if (s.getWidth() > targetW * 1.5) {
            int nw = (int) Math.max(2, targetW * 1.2);
            s = scaleDown(src, nw, (int) Math.max(2, (long) src.getHeight() * nw / src.getWidth()));
        }
        int sw = s.getWidth(), sh = s.getHeight();
        int[] spx = s.getRGB(0, 0, sw, sh, null, 0, sw);
        double[] hm = homography(q, sw, sh, bx, by, ss);
        int ow = bw * ss, oh = bh * ss;
        BufferedImage out = new BufferedImage(ow, oh, BufferedImage.TYPE_INT_ARGB);
        int[] opx = new int[ow * oh];
        for (int y = 0; y < oh; y++) {
            for (int x = 0; x < ow; x++) {
                double px = x + 0.5, py = y + 0.5;
                double d = hm[6] * px + hm[7] * py + hm[8];
                double u = (hm[0] * px + hm[1] * py + hm[2]) / d;
                double v = (hm[3] * px + hm[4] * py + hm[5]) / d;
                if (u < -0.5 || v < -0.5 || u > sw - 0.5 || v > sh - 0.5) {
                    continue;
                }
                opx[y * ow + x] = bilinear(spx, sw, sh, u - 0.5, v - 0.5);
            }
        }
        out.setRGB(0, 0, ow, oh, opx, 0, ow);
        g.drawImage(scaleDown(out, bw, bh), bx, by, null);
    }

    /// The matrix mapping output pixels (in the supersampled box) back to source pixels.
    static double[] homography(Point2D.Double[] q, int sw, int sh, int bx, int by, int ss) {
        double[][] dst = new double[4][2];
        for (int i = 0; i < 4; i++) {
            dst[i][0] = (q[i].x - bx) * ss;
            dst[i][1] = (q[i].y - by) * ss;
        }
        double[][] src = {{0, 0}, {sw, 0}, {sw, sh}, {0, sh}};
        // Solve dst -> src: 8 unknowns, h8 = 1.
        double[][] a = new double[8][9];
        for (int i = 0; i < 4; i++) {
            double x = dst[i][0], y = dst[i][1], u = src[i][0], v = src[i][1];
            a[2 * i] = new double[] {x, y, 1, 0, 0, 0, -u * x, -u * y, u};
            a[2 * i + 1] = new double[] {0, 0, 0, x, y, 1, -v * x, -v * y, v};
        }
        for (int c = 0; c < 8; c++) {
            int p = c;
            for (int r = c + 1; r < 8; r++) {
                if (Math.abs(a[r][c]) > Math.abs(a[p][c])) {
                    p = r;
                }
            }
            double[] t = a[c];
            a[c] = a[p];
            a[p] = t;
            for (int r = 0; r < 8; r++) {
                if (r != c) {
                    double f = a[r][c] / a[c][c];
                    for (int k = c; k < 9; k++) {
                        a[r][k] -= f * a[c][k];
                    }
                }
            }
        }
        double[] h = new double[9];
        for (int i = 0; i < 8; i++) {
            h[i] = a[i][8] / a[i][i];
        }
        h[8] = 1;
        return h;
    }

    static int bilinear(int[] px, int w, int h, double u, double v) {
        int x0 = (int) Math.floor(u), y0 = (int) Math.floor(v);
        double fx = u - x0, fy = v - y0;
        int c00 = at(px, w, h, x0, y0), c10 = at(px, w, h, x0 + 1, y0);
        int c01 = at(px, w, h, x0, y0 + 1), c11 = at(px, w, h, x0 + 1, y0 + 1);
        int out = 0;
        for (int sh = 0; sh <= 24; sh += 8) {
            double top = ((c00 >>> sh) & 255) * (1 - fx) + ((c10 >>> sh) & 255) * fx;
            double bot = ((c01 >>> sh) & 255) * (1 - fx) + ((c11 >>> sh) & 255) * fx;
            int ch = (int) Math.round(top * (1 - fy) + bot * fy);
            out |= Math.min(255, Math.max(0, ch)) << sh;
        }
        return out;
    }

    static int at(int[] px, int w, int h, int x, int y) {
        if (x < 0 || y < 0 || x >= w || y >= h) {
            return 0;
        }
        return px[y * w + x];
    }

    /// A soft drop shadow under the quad: the silhouette, offset down, blurred.
    static void drawShadow(Graphics2D g, Point2D.Double[] q, int w, int h) {
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (Point2D.Double p : q) {
            minY = Math.min(minY, p.y);
            maxY = Math.max(maxY, p.y);
        }
        double size = maxY - minY;
        int down = 4; // blur at quarter resolution, it is soft anyway
        int sw = Math.max(1, w / down), sh = Math.max(1, h / down);
        BufferedImage m = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D mg = m.createGraphics();
        mg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
        double off = size * 0.025;
        path.moveTo((q[0].x) / down, (q[0].y + off) / down);
        for (int i = 1; i < 4; i++) {
            path.lineTo(q[i].x / down, (q[i].y + off) / down);
        }
        path.closePath();
        mg.setColor(new Color(0, 0, 0, 120));
        mg.fill(path);
        mg.dispose();
        int radius = (int) Math.max(2, size * 0.03 / down);
        BufferedImage blurred = boxBlur(boxBlur(boxBlur(m, radius), radius), radius);
        g.drawImage(blurred, 0, 0, w, h, null);
    }

    static BufferedImage boxBlur(BufferedImage src, int r) {
        int w = src.getWidth(), h = src.getHeight();
        int[] in = src.getRGB(0, 0, w, h, null, 0, w);
        int[] tmp = new int[w * h];
        int[] out = new int[w * h];
        // Only the alpha channel matters for a black shadow.
        for (int y = 0; y < h; y++) {
            int sum = 0;
            for (int x = -r; x <= r; x++) {
                sum += alphaAt(in, w, h, x, y);
            }
            for (int x = 0; x < w; x++) {
                tmp[y * w + x] = sum / (2 * r + 1);
                sum += alphaAt(in, w, h, x + r + 1, y) - alphaAt(in, w, h, x - r, y);
            }
        }
        for (int x = 0; x < w; x++) {
            int sum = 0;
            for (int y = -r; y <= r; y++) {
                sum += y < 0 || y >= h ? 0 : tmp[y * w + x];
            }
            for (int y = 0; y < h; y++) {
                out[y * w + x] = (sum / (2 * r + 1)) << 24;
                int add = y + r + 1 < h ? tmp[(y + r + 1) * w + x] : 0;
                int sub = y - r >= 0 ? tmp[(y - r) * w + x] : 0;
                sum += add - sub;
            }
        }
        BufferedImage dst = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        dst.setRGB(0, 0, w, h, out, 0, w);
        return dst;
    }

    static int alphaAt(int[] px, int w, int h, int x, int y) {
        return x < 0 || x >= w || y < 0 || y >= h ? 0 : px[y * w + x] >>> 24;
    }

    // ------------------------------------------------------------------ feature graphic

    static int featureGraphic(Opts o) throws IOException {
        if (o.out == null) {
            throw new IllegalArgumentException("--out is required");
        }
        if (o.name.isBlank()) {
            throw new IllegalArgumentException("--name is required");
        }
        Size sz = o.size.equals("apple-iphone") ? size("google-feature") : size(o.size);
        int w = sz.w(), h = sz.h();
        Color[] bg = colours(o.bg);
        Color accent = o.accent != null ? colour(o.accent) : defaultAccent(bg);
        Color fg = o.fg != null ? colour(o.fg) : luminance(mix(bg)) > 0.6 ? new Color(0x111111) : Color.WHITE;
        Font font = font(o);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        hints(g);
        background(g, w, h, bg, accent, 0, 1, true);
        texture(img, o.texture, o.textureOpacity, 0);
        frameStyle = frameStyle(o.frame);
        boolean rtl = isRtl(o.name) || isRtl(o.tagline);
        int margin = Math.round(h * 0.12f);
        boolean hasDevice = !o.screens.isEmpty();
        int textW = hasDevice ? Math.round(w * 0.56f) : w - 2 * margin;
        int textX = rtl && hasDevice ? w - margin - textW : margin;
        int iconSize = Math.round(h * 0.26f);
        int y = margin;
        if (o.icon != null) {
            // The template's own icon in a store banner is what StoreAudit blocks as DEFAULT-ICON.
            if (md5(o.path(o.icon)).equals("1873c801d63b3df99ca247cb2c8cb0e2")) {
                throw new IllegalArgumentException(o.icon + " is the stock Codename One icon; make the app's own with"
                        + " java tools/MakeIcon.java --glyph <name> --bg <RRGGBB> --out common/icon.png");
            }
            BufferedImage icon = readImage(o.path(o.icon));
            int ix = rtl ? textX + textW - iconSize : textX;
            if (!hasDevice) {
                ix = (w - iconSize) / 2;
            }
            float rr = iconSize * 0.45f;
            // A soft shadow lifts the icon off a background of its own colour.
            for (int i = 6; i >= 1; i--) {
                float grow = iconSize * 0.012f * i;
                g.setColor(new Color(0, 0, 0, 10));
                g.fill(new RoundRectangle2D.Float(ix - grow, y - grow + iconSize * 0.04f, iconSize + 2 * grow,
                        iconSize + 2 * grow, rr + grow * 2, rr + grow * 2));
            }
            Graphics2D ig = (Graphics2D) g.create();
            ig.setClip(new RoundRectangle2D.Float(ix, y, iconSize, iconSize, rr, rr));
            ig.drawImage(scaleDown(argb(icon), iconSize, iconSize), ix, y, null);
            ig.dispose();
            g.setColor(new Color(255, 255, 255, 60));
            g.setStroke(new java.awt.BasicStroke(Math.max(1f, iconSize / 120f)));
            g.draw(new RoundRectangle2D.Float(ix + 0.5f, y + 0.5f, iconSize - 1, iconSize - 1, rr, rr));
            y += iconSize + Math.round(h * 0.06f);
        }
        Text text = new Text(o.name, o.tagline, font, fg, accent);
        Result r = new Result();
        int th = text.measure(g, textW, h * 0.17f, 2, r);
        if (o.icon == null) {
            y = (h - th) / 2;
        }
        text.draw(g, textX, y, textW, !hasDevice);
        if (hasDevice) {
            String skin = o.skins.isEmpty() ? "none" : o.skins.get(0);
            Device d = Device.of(readImage(o.path(o.screens.get(0))), skin.equals("none") ? null : Skin.load(o.path(skin)));
            BufferedImage dev = d.render();
            // The device stands at the far side, larger than the banner, cut off below.
            double scale = h * 1.25 / dev.getHeight();
            double cx = rtl ? w * 0.20 : w * 0.80;
            Point2D.Double[] quad = project(dev.getWidth() * scale, dev.getHeight() * scale,
                    rtl ? 16 : -16, 0, rtl ? -6 : 6, cx, h * 0.72);
            if (o.shadow) {
                drawShadow(g, quad, w, h);
            }
            warp(g, dev, quad);
        }
        g.dispose();
        write(img, o.path(o.out));
        System.out.println("wrote " + o.out + " (" + w + "x" + h + ")");
        // Play shows the feature graphic cropped and with a play button over the
        // centre when there is a promo video; keep the centre free of text.
        r.warnings.stream().filter(s -> !s.startsWith("no *highlighted*")).forEach(s -> System.err.println("warning: " + s));
        return 0;
    }

    // ------------------------------------------------------------------ storyboard

    /// Renders every slide of a storyboard for every locale and target into the
    /// cn1-metadata layout, then a contact sheet and a search preview per locale.
    @SuppressWarnings("unchecked")
    static int storyboard(List<String> args) throws IOException {
        if (args.isEmpty()) {
            throw new IllegalArgumentException("storyboard <storyboard.json> [--locale TAG] [--only N]");
        }
        Path file = Paths.get(args.get(0)).toAbsolutePath();
        String onlyLocale = null;
        int only = -1;
        for (int i = 1; i < args.size(); i++) {
            switch (args.get(i)) {
                case "--locale" -> onlyLocale = val(args, ++i, "--locale");
                case "--only" -> only = Integer.parseInt(val(args, ++i, "--only"));
                default -> throw new IllegalArgumentException("unknown option " + args.get(i));
            }
        }
        Map<String, Object> sb = (Map<String, Object>) new Json(Files.readString(file, StandardCharsets.UTF_8)).value();
        Path base = file.getParent();
        Path metadata = base.resolve(str(sb, "metadata", "../cn1-metadata")).normalize();
        Path previews = base.resolve(str(sb, "previews", "previews")).normalize();
        Map<String, Object> style = (Map<String, Object>) sb.getOrDefault("style", Map.of());
        Map<String, Object> locales = (Map<String, Object>) sb.getOrDefault("locales", Map.of("en-US", Map.of()));
        List<Object> targets = (List<Object>) sb.getOrDefault("targets",
                List.of(Map.of("size", "apple-iphone"), Map.of("size", "google-phone")));
        List<Object> slides = (List<Object>) sb.get("slides");
        if (slides == null || slides.isEmpty()) {
            throw new IllegalArgumentException(file + " has no slides");
        }
        boolean panorama = Boolean.TRUE.equals(style.get("panorama"));
        if (onlyLocale != null && !locales.containsKey(onlyLocale)) {
            throw new IllegalArgumentException("no locale " + onlyLocale + " in " + file + "; it has " + locales.keySet());
        }
        // Two targets writing the same store folder (iPad portrait and landscape share one
        // type) would overwrite each other's 1.png..N.png.
        Set<String> folders = new HashSet<>();
        for (Object t : targets) {
            Size sz = size(str((Map<String, Object>) t, "size", "apple-iphone"));
            if (!sz.store().isEmpty() && !folders.add(sz.store() + "/" + sz.type())) {
                throw new IllegalArgumentException("two targets write " + sz.store() + "/<locale>/screenshots/"
                        + sz.type() + "; keep one of them (" + sz.name() + ")");
            }
        }
        int status = 0;
        for (Map.Entry<String, Object> loc : locales.entrySet()) {
            String locale = loc.getKey();
            if (onlyLocale != null && !onlyLocale.equals(locale)) {
                continue;
            }
            Map<String, Object> lstyle = (Map<String, Object>) loc.getValue();
            for (Object t : targets) {
                Map<String, Object> target = (Map<String, Object>) t;
                Size sz = size(str(target, "size", "apple-iphone"));
                if (sz.store().isEmpty()) {
                    throw new IllegalArgumentException("target size " + sz.name() + " is not a store slot");
                }
                Path dir = metadata.resolve(sz.store()).resolve(locale).resolve("screenshots").resolve(sz.type());
                Files.createDirectories(dir);
                List<Path> written = new ArrayList<>();
                // A slide with "only": [size names] belongs to those slots alone, so a
                // tablet set and a phone set can tell different stories.
                List<Map<String, Object>> mine = new ArrayList<>();
                for (Object so : slides) {
                    Map<String, Object> slide = (Map<String, Object>) so;
                    List<String> onlyFor = list(slide.get("only"));
                    // "locales": a slide whose screen exists only in some languages (an RTL
                    // capture) is left out of the others rather than shown in the wrong one.
                    List<String> forLocales = list(slide.get("locales"));
                    boolean localeOk = forLocales.isEmpty() || forLocales.contains(locale)
                            || forLocales.contains(locale.split("-")[0]);
                    if (localeOk && (onlyFor.isEmpty() || onlyFor.contains(sz.name()))) {
                        mine.add(slide);
                    }
                }
                for (int n = 0; n < mine.size(); n++) {
                    if (only >= 0 && only != n + 1) {
                        continue;
                    }
                    Map<String, Object> slide = mine.get(n);
                    Map<String, Object> over = (Map<String, Object>) target.getOrDefault("override", Map.of());
                    Opts o = new Opts();
                    o.base = base;
                    o.size = sz.name();
                    applyStyle(o, style);
                    applyStyle(o, lstyle);
                    applyStyle(o, over);
                    o.layout = str(slide, "layout", o.layout);
                    if (target.get("layout") != null) {
                        o.layout = str(target, "layout", o.layout);
                    }
                    o.caption = localized(slide.get("caption"), locale);
                    o.subcaption = localized(slide.get("subcaption"), locale);
                    o.screens = screens(slide, target, locale, base);
                    // Most specific wins: the slide's skin (a foldable slide), then the slot's, then the style's.
                    o.skins = list(slide.containsKey("skin") ? slide.get("skin")
                            : target.containsKey("skin") ? target.get("skin") : style.get("skin"));
                    if (slide.get("angle") != null) {
                        o.angle = ((Number) slide.get("angle")).doubleValue();
                    }
                    if (panorama) {
                        o.panoramaIndex = n;
                        o.panoramaCount = mine.size();
                    }
                    Result r = render(o);
                    Path out = dir.resolve((n + 1) + ".png");
                    write(r.image, out);
                    written.add(out);
                    for (String wmsg : r.warnings) {
                        System.err.println("warning: " + locale + " " + sz.type() + " slide " + (n + 1) + ": " + wmsg);
                    }
                    if (r.failed) {
                        status = 1;
                    }
                }
                if (only < 0) {
                    // A full render replaces the set: numbered images left from a longer one
                    // would otherwise be pushed with it. Done after the new set is written, so
                    // a render that fails part way leaves the old images rather than none.
                    try (var old = Files.list(dir)) {
                        for (Path f : (Iterable<Path>) old::iterator) {
                            if (f.getFileName().toString().matches("[0-9]+\\.png") && !written.contains(f)) {
                                Files.delete(f);
                            }
                        }
                    }
                }
                System.out.println(locale + " " + sz.store() + "/" + sz.type() + ": " + written.size() + " image(s) in " + base.relativize(dir));
                if (!written.isEmpty()) {
                    Files.createDirectories(previews);
                    String stem = locale + "-" + sz.type();
                    write(sheet(written, Math.min(written.size(), 5), 420), previews.resolve(stem + "-sheet.png"));
                    if (sz.h() > sz.w()) {
                        write(searchStrip(written), previews.resolve(stem + "-search.png"));
                    }
                }
            }
            Object fgSpec = sb.get("featureGraphic");
            if (fgSpec instanceof Map && (onlyLocale == null || onlyLocale.equals(locale)) && only < 0) {
                Map<String, Object> f = (Map<String, Object>) fgSpec;
                Opts o = new Opts();
                o.base = base;
                applyStyle(o, style);
                applyStyle(o, lstyle);
                o.size = "google-feature";
                o.name = localized(f.getOrDefault("name", sb.get("app")), locale);
                o.tagline = localized(f.get("tagline"), locale);
                o.icon = f.get("icon") == null ? null : f.get("icon").toString();
                o.screens = f.get("screen") == null ? new ArrayList<>()
                        : new ArrayList<>(List.of(resolveLocalized(f.get("screen").toString(), locale, base)));
                o.skins = list(f.getOrDefault("skin", style.get("skin")));
                Path out = metadata.resolve("google").resolve(locale).resolve("screenshots").resolve("featureGraphic").resolve("1.png");
                Files.createDirectories(out.getParent());
                o.out = out.toString();
                featureGraphic(o);
            }
        }
        System.out.println("contact sheets and search previews in " + base.relativize(previews)
                + " -- look at them before approving the set");
        return status;
    }

    @SuppressWarnings("unchecked")
    static void applyStyle(Opts o, Map<String, Object> s) {
        if (s == null) {
            return;
        }
        if (s.get("bg") != null) {
            o.bg = s.get("bg") instanceof List ? String.join(",", (List<String>) s.get("bg")) : s.get("bg").toString();
        }
        o.accent = s.get("accent") != null ? s.get("accent").toString() : o.accent;
        o.fg = s.get("fg") != null ? s.get("fg").toString() : o.fg;
        o.font = s.get("font") != null ? s.get("font").toString() : o.font;
        o.layout = s.get("layout") != null ? s.get("layout").toString() : o.layout;
        o.captionPos = s.get("captionPos") != null ? s.get("captionPos").toString() : o.captionPos;
        if (s.get("shadow") != null) {
            o.shadow = Boolean.TRUE.equals(s.get("shadow"));
        }
        if (s.get("glow") != null) {
            o.glow = Boolean.TRUE.equals(s.get("glow"));
        }
        if (s.get("angle") != null) {
            o.angle = ((Number) s.get("angle")).doubleValue();
        }
        o.frame = s.get("frame") != null ? s.get("frame").toString() : o.frame;
        o.texture = s.get("texture") != null ? s.get("texture").toString() : o.texture;
        if (s.get("textureOpacity") instanceof Number n) {
            o.textureOpacity = n.doubleValue();
        }
    }

    /// The slide's screens for this locale and target. A path may contain
    /// `{locale}`; a missing localized capture falls back to the default one.
    @SuppressWarnings("unchecked")
    static List<String> screens(Map<String, Object> slide, Map<String, Object> target, String locale, Path base) {
        Object spec = slide.get("screens");
        if (spec == null) {
            spec = slide.get("screen");
        }
        if (target.get("screenKey") != null && slide.get(target.get("screenKey").toString()) != null) {
            spec = slide.get(target.get("screenKey").toString());
        }
        List<String> out = new ArrayList<>();
        for (String s : list(spec)) {
            out.add(resolveLocalized(s, locale, base));
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("a slide has no screen");
        }
        return out;
    }

    static String resolveLocalized(String path, String locale, Path base) {
        if (!path.contains("{locale}")) {
            return path;
        }
        String lang = locale.contains("-") ? locale.substring(0, locale.indexOf('-')) : locale;
        for (String cand : List.of(locale, lang, "default")) {
            String p = path.replace("{locale}", cand);
            if (Files.isRegularFile(base.resolve(p))) {
                if (!cand.equals(locale)) {
                    System.err.println("note: no " + locale + " capture for " + path + ", using " + cand);
                }
                return p;
            }
        }
        throw new IllegalArgumentException("no capture for " + path + " in " + locale + ", " + lang + " or default");
    }

    @SuppressWarnings("unchecked")
    static String localized(Object v, String locale) {
        if (v == null) {
            return "";
        }
        if (v instanceof Map) {
            Map<String, Object> m = (Map<String, Object>) v;
            String lang = locale.contains("-") ? locale.substring(0, locale.indexOf('-')) : locale;
            Object s = m.get(locale);
            if (s == null) {
                s = m.get(lang);
            }
            if (s == null) {
                s = m.get("default");
            }
            if (s == null) {
                System.err.println("warning: no " + locale + " text for " + m + "; caption left empty");
                return "";
            }
            return s.toString();
        }
        return v.toString();
    }

    @SuppressWarnings("unchecked")
    static List<String> list(Object v) {
        List<String> out = new ArrayList<>();
        if (v instanceof List) {
            for (Object o : (List<Object>) v) {
                out.add(o.toString());
            }
        } else if (v != null) {
            out.add(v.toString());
        }
        return out;
    }

    static String str(Map<String, Object> m, String key, String def) {
        Object v = m.get(key);
        return v == null ? def : v.toString();
    }

    // ------------------------------------------------------------------ sheets

    static int contactSheet(List<String> args) throws IOException {
        List<Path> files = new ArrayList<>();
        String out = null;
        int cols = 5;
        for (int i = 0; i < args.size(); i++) {
            switch (args.get(i)) {
                case "--out" -> out = val(args, ++i, "--out");
                case "--columns" -> cols = Integer.parseInt(val(args, ++i, "--columns"));
                default -> files.add(Paths.get(args.get(i)));
            }
        }
        if (out == null || files.isEmpty()) {
            throw new IllegalArgumentException("contact-sheet <png>... --out <png>");
        }
        write(sheet(files, cols, 420), Paths.get(out));
        System.out.println("wrote " + out);
        return 0;
    }

    static int searchPreview(List<String> args) throws IOException {
        List<Path> files = new ArrayList<>();
        String out = null;
        for (int i = 0; i < args.size(); i++) {
            if (args.get(i).equals("--out")) {
                out = val(args, ++i, "--out");
            } else {
                files.add(Paths.get(args.get(i)));
            }
        }
        if (out == null || files.isEmpty()) {
            throw new IllegalArgumentException("search-preview <png>... --out <png>");
        }
        write(searchStrip(files), Paths.get(out));
        System.out.println("wrote " + out + " -- if you cannot read the captions here, neither can a buyer");
        return 0;
    }

    /// The images side by side, each `cell` px wide, on a neutral grey.
    static BufferedImage sheet(List<Path> files, int cols, int cell) throws IOException {
        List<BufferedImage> imgs = new ArrayList<>();
        for (Path p : files) {
            imgs.add(readImage(p));
        }
        int gap = 24;
        int rows = (imgs.size() + cols - 1) / cols;
        int cellH = 0;
        for (BufferedImage i : imgs) {
            cellH = Math.max(cellH, (int) Math.round((double) i.getHeight() * cell / i.getWidth()));
        }
        int w = gap + cols * (cell + gap), h = gap + rows * (cellH + gap);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        hints(g);
        g.setColor(new Color(0xe9e9ec));
        g.fillRect(0, 0, w, h);
        for (int i = 0; i < imgs.size(); i++) {
            BufferedImage im = imgs.get(i);
            int ch = (int) Math.round((double) im.getHeight() * cell / im.getWidth());
            g.drawImage(scaleDown(im, cell, ch), gap + (i % cols) * (cell + gap), gap + (i / cols) * (cellH + gap), null);
        }
        g.dispose();
        return out;
    }

    /// The first three images at about the size an App Store search result shows them.
    static BufferedImage searchStrip(List<Path> files) throws IOException {
        List<Path> first = files.subList(0, Math.min(3, files.size()));
        int cell = 200, gap = 8, pad = 16;
        List<BufferedImage> imgs = new ArrayList<>();
        int ch = 0;
        for (Path p : first) {
            BufferedImage im = readImage(p);
            imgs.add(im);
            ch = Math.max(ch, (int) Math.round((double) im.getHeight() * cell / im.getWidth()));
        }
        int w = 2 * pad + imgs.size() * cell + (imgs.size() - 1) * gap;
        BufferedImage out = new BufferedImage(w, ch + 2 * pad, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        hints(g);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        for (int i = 0; i < imgs.size(); i++) {
            BufferedImage im = imgs.get(i);
            int h = (int) Math.round((double) im.getHeight() * cell / im.getWidth());
            int x = pad + i * (cell + gap);
            Graphics2D cg = (Graphics2D) g.create();
            cg.setClip(new RoundRectangle2D.Float(x, pad, cell, h, 18, 18));
            cg.drawImage(scaleDown(im, cell, h), x, pad, null);
            cg.dispose();
        }
        g.dispose();
        return out;
    }

    // ------------------------------------------------------------------ image helpers

    static BufferedImage readImage(Path p) throws IOException {
        if (!Files.isRegularFile(p)) {
            throw new IllegalArgumentException("no such image: " + p);
        }
        BufferedImage img = ImageIO.read(p.toFile());
        if (img == null) {
            throw new IllegalArgumentException("cannot read " + p + " (PNG or JPEG)");
        }
        return img;
    }

    /// Writes an opaque PNG: both stores refuse an alpha channel.
    static void write(BufferedImage img, Path out) throws IOException {
        BufferedImage rgb = img;
        if (img.getType() != BufferedImage.TYPE_INT_RGB) {
            rgb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = rgb.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, img.getWidth(), img.getHeight());
            g.drawImage(img, 0, 0, null);
            g.dispose();
        }
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        File f = out.toFile();
        if (!ImageIO.write(rgb, "png", f)) {
            throw new IOException("no PNG writer");
        }
    }

    static BufferedImage argb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_ARGB) {
            return src;
        }
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    /// Progressive halving then one bicubic step: a single big bicubic step aliases.
    static BufferedImage scaleDown(BufferedImage src, int tw, int th) {
        tw = Math.max(1, tw);
        th = Math.max(1, th);
        BufferedImage cur = argb(src);
        int w = cur.getWidth(), h = cur.getHeight();
        while (w / 2 >= tw && h / 2 >= th) {
            w /= 2;
            h /= 2;
            cur = resize(cur, w, h);
        }
        return w == tw && h == th ? cur : resize(cur, tw, th);
    }

    static BufferedImage resize(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /// Crops fully transparent margins (skins often carry some).
    static BufferedImage trimTransparent(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((px[y * w + x] >>> 24) > 8) {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        if (maxX < 0 || minX == 0 && minY == 0 && maxX == w - 1 && maxY == h - 1) {
            return img;
        }
        return img.getSubimage(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    static Color[] colours(String spec) {
        String[] parts = spec.split(",");
        Color[] out = new Color[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = colour(parts[i].trim());
        }
        return out.length > 2 ? new Color[] {out[0], out[1]} : out;
    }

    static Color colour(String hex) {
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        if (!h.matches("[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException("colours are RRGGBB, e.g. 1f5eff (got " + hex + ")");
        }
        return new Color(Integer.parseInt(h, 16));
    }

    static Color mix(Color[] c) {
        if (c.length == 1) {
            return c[0];
        }
        return new Color((c[0].getRed() + c[1].getRed()) / 2, (c[0].getGreen() + c[1].getGreen()) / 2,
                (c[0].getBlue() + c[1].getBlue()) / 2);
    }

    /// A highlight that reads on the background: warm yellow on dark, deep blue on light.
    static Color defaultAccent(Color[] bg) {
        return luminance(mix(bg)) > 0.6 ? new Color(0x1f5eff) : new Color(0xffd23f);
    }

    static Color withAlpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    static double luminance(Color c) {
        return (0.2126 * c.getRed() + 0.7152 * c.getGreen() + 0.0722 * c.getBlue()) / 255.0;
    }

    // ------------------------------------------------------------------ json

    /// Just enough JSON for a storyboard: objects keep their key order.
    static final class Json {
        final String s;
        int i;

        Json(String s) {
            this.s = s;
        }

        Object value() {
            ws();
            if (i >= s.length()) {
                throw err("unexpected end");
            }
            char c = s.charAt(i);
            switch (c) {
                case '{': return object();
                case '[': return array();
                case '"': return string();
                case 't': return lit("true", Boolean.TRUE);
                case 'f': return lit("false", Boolean.FALSE);
                case 'n': return lit("null", null);
                default: return number();
            }
        }

        Map<String, Object> object() {
            Map<String, Object> m = new LinkedHashMap<>();
            i++;
            ws();
            if (peek() == '}') {
                i++;
                return m;
            }
            while (true) {
                ws();
                String k = string();
                ws();
                expect(':');
                m.put(k, value());
                ws();
                if (peek() == ',') {
                    i++;
                } else {
                    expect('}');
                    return m;
                }
            }
        }

        List<Object> array() {
            List<Object> l = new ArrayList<>();
            i++;
            ws();
            if (peek() == ']') {
                i++;
                return l;
            }
            while (true) {
                l.add(value());
                ws();
                if (peek() == ',') {
                    i++;
                } else {
                    expect(']');
                    return l;
                }
            }
        }

        String string() {
            expect('"');
            StringBuilder b = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') {
                    return b.toString();
                }
                if (c == '\\') {
                    char e = s.charAt(i++);
                    switch (e) {
                        case 'n' -> b.append('\n');
                        case 't' -> b.append('\t');
                        case 'r' -> b.append('\r');
                        case 'b' -> b.append('\b');
                        case 'f' -> b.append('\f');
                        case 'u' -> {
                            b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                            i += 4;
                        }
                        default -> b.append(e);
                    }
                } else {
                    b.append(c);
                }
            }
            throw err("unterminated string");
        }

        Object number() {
            int st = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) {
                i++;
            }
            if (st == i) {
                throw err("unexpected character '" + s.charAt(i) + "'");
            }
            return Double.parseDouble(s.substring(st, i));
        }

        Object lit(String word, Object v) {
            if (!s.startsWith(word, i)) {
                throw err("expected " + word);
            }
            i += word.length();
            return v;
        }

        void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
        }

        char peek() {
            return i < s.length() ? s.charAt(i) : 0;
        }

        void expect(char c) {
            if (peek() != c) {
                throw err("expected '" + c + "'");
            }
            i++;
        }

        IllegalArgumentException err(String m) {
            int line = 1;
            for (int k = 0; k < Math.min(i, s.length()); k++) {
                if (s.charAt(k) == '\n') {
                    line++;
                }
            }
            return new IllegalArgumentException("storyboard JSON line " + line + ": " + m);
        }
    }
}
