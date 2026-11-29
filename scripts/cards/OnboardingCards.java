import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * The bot's look (issue #47): its header cards (1200x600 PNGs), profile photo and empty-chat picture. A navy night
 * sky warms to an alpenglow-pink dawn behind a low ridge; headings are cloud grey, accents pink. Each card's title
 * is the question or the point itself, so the card reads on its own. The logo, icons and scenery are all drawn
 * here, so there's no third-party artwork to license.
 *
 * <p>Usage: {@code java -Djava.awt.headless=true OnboardingCards.java <cards-dir> [<brand-dir>] [--logo=a]}. With
 * a brand dir it also writes the profile photo (avatar.jpg) and the empty-chat picture (description.png). The
 * logo is the mountain dawn; {@code --logo=a} draws the alternative, a bird over a sun rising from the water.
 */
public class OnboardingCards {

    static final int W = 1200, H = 600;

    // Navy night, cloud grey, alpenglow pink (the pink light on mountain peaks at dawn).
    static final Color NAVY_TOP = new Color(0x10172E);
    static final Color NAVY_BOTTOM = new Color(0x1F2A4C);
    static final Color NAVY = new Color(0x1B2440);
    static final Color RIDGE_FAR = new Color(0x27325A);
    static final Color RIDGE_NEAR = new Color(0x303D69);
    static final Color SLOPE_LIT = new Color(0x3C4A7C);
    static final Color SLOPE_SHADE = new Color(0x2B3761);
    static final Color TILE = new Color(0x253052);
    static final Color TRACK = new Color(0x36426A);
    static final Color CLOUD = new Color(0xEEF1F6);
    static final Color CLOUD_MUTED = new Color(0xA9B3C8);
    static final Color ALPENGLOW = new Color(0xF29CB0);
    static final Color ALPENGLOW_SOFT = new Color(0xF7C6D2);
    static final int STEPS = 5;

    static char logo = 'b';

    record Card(String file, String title, String subtitle, int step, String icon) {}

    static final List<Card> CARDS = List.of(
            new Card("welcome", "EarlyBird", "Tech jobs in India, the minute they open", 0, null),
            new Card("step-1-roles", "Which roles?", "Pick every kind of work you want", 1, "briefcase"),
            new Card("step-2-locations", "Where can you work?", "Cities in India, or remote", 2, "pin"),
            new Card("step-3-experience", "How much experience?", "Full-time work so far, not internships", 3, "stairs"),
            new Card("step-4-internships", "Internships too?", "Or full-time jobs only", 4, "cap"),
            new Card("step-5-resume", "Add your resume", "Optional: I keep the skills, never the file", 5, "document"),
            new Card("all-set", "You’re all set", "Alerts are on. New jobs reach you here.", 0, "check"),
            new Card("skills", "Your skills", "Read from your resume, yours to edit", 0, "sparkle"),
            new Card("prefs", "Your preferences", "Roles, places and alerts, all changeable", 0, "sliders"),
            new Card("jobs", "Best matches now", "Open jobs that fit you, best first", 0, "target"),
            new Card("digest", "Evening digest", "Today’s matches, all in one place", 0, "moon"),
            new Card("stats", "Your week", "Alerts and feedback, last 7 days", 0, "bars"),
            new Card("help", "Commands", "Everything EarlyBird can do", 0, "list"));

    /** The welcome card's three promises. */
    static final List<String> PROMISES = List.of("Matched to you", "Within minutes", "Free");

    public static void main(String[] args) throws Exception {
        List<String> paths = new java.util.ArrayList<>();
        for (String arg : args) {
            if (arg.startsWith("--logo=")) {
                logo = arg.substring("--logo=".length()).charAt(0);
            } else {
                paths.add(arg);
            }
        }
        File out = new File(paths.get(0));
        out.mkdirs();
        for (Card c : CARDS) {
            ImageIO.write(render(c), "png", new File(out, c.file() + ".png"));
        }
        System.out.println(CARDS.size() + " cards -> " + out);
        if (paths.size() > 1) { // the bot's profile photo and empty-chat picture (issues #41, #47)
            File brand = new File(paths.get(1));
            brand.mkdirs();
            writeJpeg(avatar(), new File(brand, "avatar.jpg"));
            ImageIO.write(descriptionPicture(), "png", new File(brand, "description.png"));
            System.out.println("profile photo and description picture -> " + brand);
        }
    }

    // ------------------------------------------------------------------------------------ cards

    static BufferedImage render(Card c) {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas(img);
        dawn(g, W, H, true);
        if (c.icon() == null) {
            hero(g, W, H, 0);
            g.dispose();
            return img;
        }

        // Brand, top left; the step, top right.
        drawLogo(g, 118, 82, 54);
        g.setColor(CLOUD);
        g.setFont(font(true, 30));
        g.drawString("EarlyBird", 160, 93);
        if (c.step() > 0) {
            String label = "STEP " + c.step() + " OF " + STEPS;
            g.setFont(font(true, 22).deriveFont(java.util.Map.of(java.awt.font.TextAttribute.TRACKING, 0.12)));
            g.setColor(ALPENGLOW);
            g.drawString(label, W - 96 - g.getFontMetrics().stringWidth(label), 92);
        }

        // Icon tile, then the title (the question or the point) and one line under it.
        int tx = 96, ts = 196, ty = 176;
        g.setColor(TILE);
        g.fill(new RoundRectangle2D.Double(tx, ty, ts, ts, 52, 52));
        g.setColor(ALPENGLOW);
        drawIcon(g, c.icon(), tx + ts / 2.0, ty + ts / 2.0);

        int x = tx + ts + 52, maxW = W - 96 - x;
        g.setColor(CLOUD);
        g.setFont(fit(g, c.title(), true, 74, maxW));
        g.drawString(c.title(), x, ty + 92);
        g.setColor(CLOUD_MUTED);
        g.setFont(fit(g, c.subtitle(), false, 34, maxW));
        g.drawString(c.subtitle(), x, ty + 146);

        // Progress, for the five setup steps.
        if (c.step() > 0) {
            int gap = 12, h = 10, y = ty + 180;
            double seg = (maxW - gap * (STEPS - 1)) / (double) STEPS;
            for (int i = 0; i < STEPS; i++) {
                g.setColor(i < c.step() ? ALPENGLOW : TRACK);
                g.fill(new RoundRectangle2D.Double(x + i * (seg + gap), y, seg, h, h, h));
            }
        }
        g.dispose();
        return img;
    }

    /** The welcome composition: the logo, the name, the promise and its three points, centred as one block. */
    static void hero(Graphics2D g, int w, int h, int lift) {
        String tagline = CARDS.getFirst().subtitle();
        Font title = font(true, 92), line = font(false, 38), chip = font(true, 24);
        int logoBox = 232, gap = 56;
        int textW = Math.max(g.getFontMetrics(title).stringWidth("EarlyBird"),
                Math.max(g.getFontMetrics(line).stringWidth(tagline), chipsWidth(g, chip)));
        int left = (w - (logoBox + gap + textW)) / 2, top = h / 2 - 150 - lift;
        drawLogo(g, left + logoBox / 2.0, top + 132, logoBox);
        int x = left + logoBox + gap;
        g.setColor(CLOUD);
        g.setFont(title);
        g.drawString("EarlyBird", x, top + 120);
        g.setColor(CLOUD_MUTED);
        g.setFont(line);
        g.drawString(tagline, x, top + 182);
        chips(g, chip, x, top + 222);
    }

    static int chipsWidth(Graphics2D g, Font f) {
        int total = 0;
        for (String p : PROMISES) {
            total += g.getFontMetrics(f).stringWidth(p) + 40 + 14;
        }
        return total - 14;
    }

    static void chips(Graphics2D g, Font f, int x, int y) {
        g.setFont(f);
        for (String label : PROMISES) {
            int pw = g.getFontMetrics(f).stringWidth(label) + 40, ph = 46;
            g.setColor(new Color(242, 156, 176, 38));
            g.fill(new RoundRectangle2D.Double(x, y, pw, ph, ph, ph));
            g.setColor(ALPENGLOW);
            g.drawString(label, x + 20, y + 31);
            x += pw + 14;
        }
    }

    /** The bot's profile photo: the logo on the night sky. Telegram shows it as a circle and wants a JPEG. */
    static BufferedImage avatar() {
        int s = 640;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas(img);
        dawn(g, s, s, false);
        // Sized so the range's feet clear Telegram's circular crop, and centred on the mark's own height.
        drawLogo(g, s / 2.0, s / 2.0 + (logo == 'a' ? -10 : 12), 470);
        g.dispose();
        return img;
    }

    /**
     * The picture above the description in an empty chat with the bot, set in BotFather (Edit Bot → Edit Description
     * Picture), since the Bot API can't set it: the welcome card at 16:9.
     */
    static BufferedImage descriptionPicture() {
        int w = 1280, h = 720;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas(img);
        dawn(g, w, h, true);
        hero(g, w, h, 30);
        g.dispose();
        return img;
    }

    // ------------------------------------------------------------------------------------ scenery

    /** A canvas with the quality settings every card uses. */
    static Graphics2D canvas(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g;
    }

    /** Night warming to dawn: navy from top to bottom, a pink glow low on the right, and two soft ridges. */
    static void dawn(Graphics2D g, int w, int h, boolean ridges) {
        g.setPaint(new GradientPaint(0, 0, NAVY_TOP, 0, h, NAVY_BOTTOM));
        g.fillRect(0, 0, w, h);
        g.setPaint(new RadialGradientPaint(new Point2D.Double(w * 0.80, h * 1.02), h * 0.72f,
                new float[] {0f, 0.55f, 1f}, new Color[] {new Color(242, 156, 176, 96), new Color(242, 156, 176, 30),
                        new Color(242, 156, 176, 0)}));
        g.fillRect(0, 0, w, h);
        if (!ridges) {
            return;
        }
        double s = h / 600.0;
        g.setColor(RIDGE_FAR);
        g.fill(ridge(w, h, s, new double[][] {{0, 70}, {0.10, 112}, {0.19, 80}, {0.30, 132}, {0.40, 88}, {0.50, 122},
                {0.60, 84}, {0.72, 146}, {0.83, 94}, {0.92, 120}, {1.0, 86}}));
        g.setColor(RIDGE_NEAR);
        g.fill(ridge(w, h, s, new double[][] {{0, 38}, {0.12, 60}, {0.25, 32}, {0.38, 64}, {0.52, 36}, {0.65, 68},
                {0.78, 40}, {0.90, 62}, {1.0, 42}}));
    }

    static Shape ridge(int w, int h, double s, double[][] points) {
        GeneralPath p = new GeneralPath();
        p.moveTo(0, h);
        for (double[] pt : points) {
            p.lineTo(pt[0] * w, h - pt[1] * s);
        }
        p.lineTo(w, h);
        p.closePath();
        return p;
    }

    // ------------------------------------------------------------------------------------ the logo

    static void drawLogo(Graphics2D g, double cx, double cy, double s) {
        if (logo == 'a') {
            drawBirdOverSun(g, cx, cy, s);
        } else {
            drawMountainDawn(g, cx, cy, s);
        }
    }

    /** A gull in flight: two wings that taper to their tips, thickest where they meet. */
    static Shape bird(double cx, double cy, double w) {
        GeneralPath p = new GeneralPath();
        p.moveTo(cx - 0.50 * w, cy - 0.04 * w);
        p.quadTo(cx - 0.25 * w, cy - 0.32 * w, cx, cy + 0.02 * w);
        p.quadTo(cx + 0.25 * w, cy - 0.32 * w, cx + 0.50 * w, cy - 0.04 * w);
        p.quadTo(cx + 0.23 * w, cy - 0.17 * w, cx, cy + 0.15 * w);
        p.quadTo(cx - 0.23 * w, cy - 0.17 * w, cx - 0.50 * w, cy - 0.04 * w);
        p.closePath();
        return p;
    }

    /**
     * The logo: a bird crossing the sun as it rises behind two snowy peaks, the snow on their sunward faces lit
     * pink. The sun stops at the range's base, so the mark sits on a straight line.
     */
    static void drawMountainDawn(Graphics2D g, double cx, double cy, double s) {
        double r = 0.33 * s, sunY = cy - 0.02 * s, base = cy + 0.26 * s;
        Area sun = new Area(new Ellipse2D.Double(cx - r, sunY - r, 2 * r, 2 * r));
        sun.intersect(new Area(new Rectangle2D.Double(cx - s, cy - s, 2 * s, base - (cy - s))));
        g.setColor(ALPENGLOW);
        g.fill(sun);

        Area range = new Area(poly(cx, cy, s, new double[][] {
                {-0.56, 0.26}, {-0.36, 0.06}, {-0.29, 0.10}, {-0.10, -0.12}, {0.04, 0.08}, {0.10, 0.05},
                {0.27, -0.06}, {0.56, 0.26}}));
        // Each peak's sunward (left) face, split from its apex by a slightly slanted ridge.
        Area lit = new Area(poly(cx, cy, s, new double[][] {{-1.2, 0.26}, {-0.10, -0.12}, {-0.02, 0.26}}));
        lit.add(new Area(poly(cx, cy, s, new double[][] {{0.0, 0.26}, {0.27, -0.06}, {0.33, 0.26}})));
        // Snow caps the two summits only: a ragged snowline on each, none in the saddle between them.
        Area snowRegion = new Area(poly(cx, cy, s, new double[][] {
                {-0.70, -0.60}, {0.70, -0.60}, {0.70, 0.02}, {0.36, 0.02}, {0.32, 0.035}, {0.28, 0.01},
                {0.24, 0.03}, {0.20, 0.0}, {0.12, -0.03}, {0.03, -0.03}, {-0.02, -0.03}, {-0.05, -0.01},
                {-0.09, -0.04}, {-0.13, -0.015}, {-0.18, -0.04}, {-0.70, -0.04}}));
        Area snow = new Area(range);
        snow.intersect(snowRegion);
        Area slopes = new Area(range);
        slopes.subtract(snow);
        fillSplit(g, slopes, lit, SLOPE_LIT, SLOPE_SHADE);
        fillSplit(g, snow, lit, ALPENGLOW_SOFT, CLOUD);

        g.setColor(NAVY);
        g.fill(bird(cx + 0.03 * s, cy - 0.20 * s, 0.34 * s));
    }

    /** The alternative logo ({@code --logo=a}): a bird crossing a sun that rises out of the water. */
    static void drawBirdOverSun(Graphics2D g, double cx, double cy, double s) {
        double horizon = cy + 0.17 * s, r = 0.36 * s, gap = 0.05 * s;
        Area sun = new Area(new Ellipse2D.Double(cx - r, horizon + 0.04 * s - r, 2 * r, 2 * r));
        sun.intersect(new Area(new Rectangle2D.Double(cx - s, cy - s, 2 * s, horizon - gap - (cy - s))));
        g.setColor(ALPENGLOW);
        g.fill(sun);
        g.setColor(NAVY);
        g.fill(bird(cx + 0.01 * s, horizon - 0.21 * s, 0.40 * s));
        g.setColor(CLOUD);
        g.setStroke(new BasicStroke((float) (0.05 * s), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(cx - 0.46 * s, horizon, cx + 0.46 * s, horizon));
        g.draw(new Line2D.Double(cx - 0.26 * s, horizon + 0.11 * s, cx + 0.26 * s, horizon + 0.11 * s));
    }

    /** Fills {@code shape}: the part inside {@code lit} in one colour, the rest in the other. */
    static void fillSplit(Graphics2D g, Area shape, Area lit, Color litColor, Color shadeColor) {
        Area a = new Area(shape);
        a.intersect(lit);
        Area b = new Area(shape);
        b.subtract(lit);
        g.setColor(litColor);
        g.fill(a);
        g.setColor(shadeColor);
        g.fill(b);
    }

    /** A polygon from points given as fractions of {@code s}, relative to the centre. */
    static Shape poly(double cx, double cy, double s, double[][] pts) {
        GeneralPath p = new GeneralPath();
        p.moveTo(cx + pts[0][0] * s, cy + pts[0][1] * s);
        for (int i = 1; i < pts.length; i++) {
            p.lineTo(cx + pts[i][0] * s, cy + pts[i][1] * s);
        }
        p.closePath();
        return p;
    }

    // ------------------------------------------------------------------------------------ helpers

    /** JPEG at high quality: Telegram wants profile photos as JPEG, and recompresses them anyway. */
    static void writeJpeg(BufferedImage img, File file) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.95f);
        file.delete(); // the stream below overwrites in place without truncating
        try (ImageOutputStream out = ImageIO.createImageOutputStream(file)) {
            writer.setOutput(out);
            writer.write(null, new IIOImage(img, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    static Font font(boolean semibold, int size) {
        return new Font(semibold ? "Segoe UI Semibold" : "Segoe UI", Font.PLAIN, size);
    }

    /** The largest size up to {@code size} at which {@code text} fits {@code maxWidth}. */
    static Font fit(Graphics2D g, String text, boolean semibold, int size, int maxWidth) {
        Font f = font(semibold, size);
        FontMetrics fm = g.getFontMetrics(f);
        while (fm.stringWidth(text) > maxWidth && size > 12) {
            f = font(semibold, --size);
            fm = g.getFontMetrics(f);
        }
        return f;
    }

    static void stroke(Graphics2D g, float w) {
        g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    }

    /** Line icons, drawn in the current colour (alpenglow on the cards). */
    static void drawIcon(Graphics2D g, String icon, double cx, double cy) {
        stroke(g, 10f);
        switch (icon) {
            case "briefcase" -> {
                g.draw(new RoundRectangle2D.Double(cx - 58, cy - 28, 116, 80, 20, 20));
                g.draw(new RoundRectangle2D.Double(cx - 22, cy - 52, 44, 24, 12, 12));
                g.draw(new Line2D.Double(cx - 58, cy + 6, cx + 58, cy + 6));
            }
            case "pin" -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(cx, cy + 64);
                p.curveTo(cx - 28, cy + 28, cx - 49, cy + 4, cx - 49, cy - 19);
                p.curveTo(cx - 49, cy - 49, cx - 26, cy - 66, cx, cy - 66);
                p.curveTo(cx + 26, cy - 66, cx + 49, cy - 49, cx + 49, cy - 19);
                p.curveTo(cx + 49, cy + 4, cx + 28, cy + 28, cx, cy + 64);
                p.closePath();
                g.draw(p);
                g.draw(new Ellipse2D.Double(cx - 16, cy - 35, 32, 32));
            }
            case "stairs" -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(cx - 60, cy + 52);
                p.lineTo(cx - 60, cy + 18);
                p.lineTo(cx - 20, cy + 18);
                p.lineTo(cx - 20, cy - 16);
                p.lineTo(cx + 20, cy - 16);
                p.lineTo(cx + 20, cy - 50);
                p.lineTo(cx + 60, cy - 50);
                g.draw(p);
                g.draw(new Line2D.Double(cx - 60, cy + 52, cx + 60, cy + 52));
            }
            case "cap" -> {
                GeneralPath top = new GeneralPath();
                top.moveTo(cx, cy - 50);
                top.lineTo(cx + 68, cy - 17);
                top.lineTo(cx, cy + 15);
                top.lineTo(cx - 68, cy - 17);
                top.closePath();
                g.draw(top);
                GeneralPath body = new GeneralPath();
                body.moveTo(cx - 38, cy);
                body.lineTo(cx - 38, cy + 32);
                body.curveTo(cx - 38, cy + 50, cx + 38, cy + 50, cx + 38, cy + 32);
                body.lineTo(cx + 38, cy);
                g.draw(body);
                g.draw(new Line2D.Double(cx + 68, cy - 17, cx + 68, cy + 28));
            }
            case "document" -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(cx - 44, cy - 62);
                p.lineTo(cx + 17, cy - 62);
                p.lineTo(cx + 47, cy - 32);
                p.lineTo(cx + 47, cy + 62);
                p.lineTo(cx - 44, cy + 62);
                p.closePath();
                g.draw(p);
                g.draw(new Line2D.Double(cx - 21, cy - 8, cx + 24, cy - 8));
                g.draw(new Line2D.Double(cx - 21, cy + 17, cx + 24, cy + 17));
                g.draw(new Line2D.Double(cx - 21, cy + 42, cx + 5, cy + 42));
            }
            case "check" -> {
                g.draw(new Ellipse2D.Double(cx - 62, cy - 62, 124, 124));
                GeneralPath p = new GeneralPath();
                p.moveTo(cx - 30, cy + 2);
                p.lineTo(cx - 7, cy + 25);
                p.lineTo(cx + 32, cy - 19);
                g.draw(p);
            }
            case "sparkle" -> {
                drawSpark(g, cx - 10, cy + 8, 50);
                drawSpark(g, cx + 44, cy - 44, 19);
            }
            case "sliders" -> {
                double[] ys = {cy - 42, cy, cy + 42};
                double[] knobs = {cx + 22, cx - 24, cx + 8};
                for (int i = 0; i < 3; i++) {
                    g.draw(new Line2D.Double(cx - 60, ys[i], cx + 60, ys[i]));
                    g.setColor(TILE);
                    g.fill(new Ellipse2D.Double(knobs[i] - 14, ys[i] - 14, 28, 28));
                    g.setColor(ALPENGLOW);
                    g.draw(new Ellipse2D.Double(knobs[i] - 14, ys[i] - 14, 28, 28));
                }
            }
            case "target" -> {
                g.draw(new Ellipse2D.Double(cx - 62, cy - 62, 124, 124));
                g.draw(new Ellipse2D.Double(cx - 32, cy - 32, 64, 64));
                g.fill(new Ellipse2D.Double(cx - 9, cy - 9, 18, 18));
            }
            case "moon" -> {
                Area moon = new Area(new Ellipse2D.Double(cx - 60, cy - 56, 116, 116));
                moon.subtract(new Area(new Ellipse2D.Double(cx - 24, cy - 82, 112, 112)));
                g.draw(moon);
                drawSpark(g, cx + 42, cy + 28, 15);
                drawSpark(g, cx + 58, cy - 10, 8);
            }
            case "bars" -> {
                g.draw(new Line2D.Double(cx - 60, cy + 56, cx + 60, cy + 56));
                g.draw(new Line2D.Double(cx - 38, cy + 34, cx - 38, cy + 6));
                g.draw(new Line2D.Double(cx, cy + 34, cx, cy - 44));
                g.draw(new Line2D.Double(cx + 38, cy + 34, cx + 38, cy - 15));
            }
            case "list" -> {
                for (int i = -1; i <= 1; i++) {
                    double y = cy + i * 38;
                    g.fill(new Ellipse2D.Double(cx - 62, y - 8, 16, 16));
                    g.draw(new Line2D.Double(cx - 26, y, cx + 60, y));
                }
            }
            default -> throw new IllegalArgumentException(icon);
        }
    }

    /** A four-pointed sparkle with concave sides. */
    static void drawSpark(Graphics2D g, double cx, double cy, double r) {
        GeneralPath p = new GeneralPath();
        double k = r * 0.18;
        p.moveTo(cx, cy - r);
        p.quadTo(cx + k, cy - k, cx + r, cy);
        p.quadTo(cx + k, cy + k, cx, cy + r);
        p.quadTo(cx - k, cy + k, cx - r, cy);
        p.quadTo(cx - k, cy - k, cx, cy - r);
        p.closePath();
        g.fill(p);
    }
}
