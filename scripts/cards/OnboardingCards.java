import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * Header cards for the bot's own messages (onboarding, preferences, /jobs, digest...). 1200x600 PNGs in the same
 * style as the company logo cards: white, one accent colour, Segoe UI. Every icon is drawn here with strokes, so the
 * cards need no third-party artwork.
 * Usage: java -Djava.awt.headless=true OnboardingCards.java <out-dir> [<brand-dir>]. With a brand dir it also writes
 * the bot's profile photo (avatar.jpg) and description picture (description.png).
 */
public class OnboardingCards {

    static final int W = 1200, H = 600;
    static final Color BG = Color.WHITE;
    static final Color INK = new Color(0x16181D);
    static final Color MUTED = new Color(0x6B7280);
    static final Color ACCENT = new Color(0xE8710A);
    static final Color TINT = new Color(0xFFF3E6);
    static final Color TRACK = new Color(0xECEEF1);
    static final Color GLOW = new Color(0xFFF7EE);
    static final int STEPS = 5;

    record Card(String file, String title, String subtitle, int step, String icon) {}

    static final List<Card> CARDS = List.of(
            new Card("welcome", "EarlyBird", "New jobs, the minute they go live", 0, "sunrise"),
            new Card("step-1-roles", "Roles", "What kind of work do you want?", 1, "briefcase"),
            new Card("step-2-locations", "Locations", "Where can you work?", 2, "pin"),
            new Card("step-3-experience", "Experience", "How much full-time experience?", 3, "stairs"),
            new Card("step-4-internships", "Internships", "Should I include internships?", 4, "cap"),
            new Card("step-5-resume", "Resume", "Your skills, read from your PDF", 5, "document"),
            new Card("all-set", "You're all set", "Alerts are on", 0, "check"),
            new Card("skills", "Your skills", "Read from your resume", 0, "sparkle"),
            new Card("prefs", "Preferences", "Change roles, places and alerts", 0, "sliders"),
            new Card("jobs", "Best matches", "Your top open jobs right now", 0, "target"),
            new Card("digest", "Evening digest", "Today's matches in one place", 0, "moon"),
            new Card("stats", "Your week", "Alerts and feedback, last 7 days", 0, "bars"),
            new Card("help", "Commands", "Everything EarlyBird can do", 0, "list"));

    public static void main(String[] args) throws Exception {
        File out = new File(args[0]);
        out.mkdirs();
        for (Card c : CARDS) {
            ImageIO.write(render(c), "png", new File(out, c.file() + ".png"));
        }
        System.out.println(CARDS.size() + " cards -> " + out);
        if (args.length > 1) { // the bot's profile photo and description picture (issue #41)
            File brand = new File(args[1]);
            brand.mkdirs();
            writeJpeg(avatar(), new File(brand, "avatar.jpg"));
            ImageIO.write(descriptionPicture(), "png", new File(brand, "description.png"));
            System.out.println("profile photo and description picture -> " + brand);
        }
    }

    static BufferedImage render(Card c) {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas(img);
        g.setColor(BG);
        g.fillRect(0, 0, W, H);
        drawCornerSun(g, W, H);

        // Brand mark, top left: a small sunrise and the name (the welcome card spells the name out large).
        if (!c.file().equals("welcome")) {
            drawSunrise(g, 86, 86, 18, 4.5f, ACCENT);
            g.setFont(font(true, 30));
            g.setColor(INK);
            g.drawString("EarlyBird", 132, 96);
        }

        if (c.step() > 0) {
            String label = "STEP " + c.step() + " OF " + STEPS;
            g.setFont(font(true, 24).deriveFont(java.util.Map.of(java.awt.font.TextAttribute.TRACKING, 0.08)));
            FontMetrics fm = g.getFontMetrics();
            g.setColor(MUTED);
            g.drawString(label, W - 84 - fm.stringWidth(label), 96);
        }

        // Icon tile. Without a progress bar the block sits lower, so the card doesn't look top-heavy.
        int tx = 96, ts = 220, ty = c.step() > 0 ? 190 : 214;
        g.setColor(TINT);
        g.fill(new RoundRectangle2D.Double(tx, ty, ts, ts, 56, 56));
        g.setColor(ACCENT);
        drawIcon(g, c.icon(), tx + ts / 2.0, ty + ts / 2.0);

        // Title and subtitle.
        int x = tx + ts + 56;
        g.setColor(INK);
        g.setFont(font(true, 76));
        g.drawString(c.title(), x, ty + 104);
        g.setColor(MUTED);
        g.setFont(font(false, 36));
        g.drawString(c.subtitle(), x, ty + 166);

        // Progress, for the five setup steps.
        if (c.step() > 0) {
            int left = 96, right = W - 96, gap = 14, h = 12, y = 500;
            double seg = (right - left - gap * (STEPS - 1)) / (double) STEPS;
            for (int i = 0; i < STEPS; i++) {
                g.setColor(i < c.step() ? ACCENT : TRACK);
                g.fill(new RoundRectangle2D.Double(left + i * (seg + gap), y, seg, h, h, h));
            }
        }
        g.dispose();
        return img;
    }

    /**
     * The bot's profile photo: the welcome card's sunrise, in white on the accent colour. Telegram shows it as a
     * circle and wants a JPEG. The mark sits a little above the centre, because the heavy half-sun and horizon pull
     * the eye down.
     */
    static BufferedImage avatar() {
        int s = 640;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas(img);
        g.setPaint(new GradientPaint(0, 0, new Color(0xF28A2C), 0, s, new Color(0xE0660A)));
        g.fillRect(0, 0, s, s);
        double r = 112;
        drawSunrise(g, s / 2.0, s / 2.0 + 0.925 * r - 8, r, 32f, Color.WHITE);
        g.dispose();
        return img;
    }

    /**
     * The picture above the description in an empty chat with the bot, set in BotFather (Edit Bot → Edit Description
     * Picture), since the Bot API can't set it. It's the welcome card's look at 16:9, centred, with text large
     * enough to read in a phone's chat bubble.
     */
    static BufferedImage descriptionPicture() {
        int w = 1280, h = 720;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas(img);
        g.setColor(BG);
        g.fillRect(0, 0, w, h);
        drawCornerSun(g, w, h);

        String title = "EarlyBird", subtitle = "New jobs, the minute they go live";
        Font titleFont = font(true, 92), subtitleFont = font(false, 44);
        int ts = 260, gap = 64;
        int textW = Math.max(g.getFontMetrics(titleFont).stringWidth(title),
                g.getFontMetrics(subtitleFont).stringWidth(subtitle));
        int tx = (w - (ts + gap + textW)) / 2, ty = (h - ts) / 2 - 12;
        g.setColor(TINT);
        g.fill(new RoundRectangle2D.Double(tx, ty, ts, ts, 66, 66));
        drawSunrise(g, tx + ts / 2.0, ty + ts / 2.0 + 26, 50, 13f, ACCENT);

        int x = tx + ts + gap;
        g.setColor(INK);
        g.setFont(titleFont);
        g.drawString(title, x, ty + 124);
        g.setColor(MUTED);
        g.setFont(subtitleFont);
        g.drawString(subtitle, x, ty + 198);
        g.dispose();
        return img;
    }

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

    /** A faint sun rising in the bottom-right corner: warmth, without competing with the content. */
    static void drawCornerSun(Graphics2D g, int w, int h) {
        g.setColor(GLOW);
        g.fill(new Ellipse2D.Double(w - 330, h - 210, 560, 560));
        g.setColor(new Color(0xFFEFDD));
        stroke(g, 6f);
        for (int deg : new int[] {105, 130, 155}) {
            double a = Math.toRadians(deg), cx = w - 50, cy = h + 70;
            g.draw(new Line2D.Double(cx + Math.cos(a) * 320, cy - Math.sin(a) * 320,
                    cx + Math.cos(a) * 372, cy - Math.sin(a) * 372));
        }
    }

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

    static void stroke(Graphics2D g, float w) {
        g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    }

    /** Half a sun on a horizon line, with three short rays. */
    static void drawSunrise(Graphics2D g, double cx, double cy, double r, float w, Color color) {
        g.setColor(color);
        stroke(g, w);
        g.draw(new Arc2D.Double(cx - r, cy - r, 2 * r, 2 * r, 0, 180, Arc2D.OPEN));
        g.draw(new Line2D.Double(cx - r * 1.7, cy, cx + r * 1.7, cy));
        for (int deg : new int[] {45, 90, 135}) {
            double a = Math.toRadians(deg);
            g.draw(new Line2D.Double(cx + Math.cos(a) * r * 1.4, cy - Math.sin(a) * r * 1.4,
                    cx + Math.cos(a) * r * 1.85, cy - Math.sin(a) * r * 1.85));
        }
    }

    static void drawIcon(Graphics2D g, String icon, double cx, double cy) {
        float w = 11f;
        stroke(g, w);
        switch (icon) {
            case "sunrise" -> drawSunrise(g, cx, cy + 22, 42, w, ACCENT);
            case "briefcase" -> {
                g.draw(new RoundRectangle2D.Double(cx - 62, cy - 30, 124, 84, 22, 22));
                g.draw(new RoundRectangle2D.Double(cx - 24, cy - 56, 48, 26, 14, 14));
                g.draw(new Line2D.Double(cx - 62, cy + 6, cx + 62, cy + 6));
            }
            case "pin" -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(cx, cy + 68);
                p.curveTo(cx - 30, cy + 30, cx - 52, cy + 4, cx - 52, cy - 20);
                p.curveTo(cx - 52, cy - 52, cx - 28, cy - 70, cx, cy - 70);
                p.curveTo(cx + 28, cy - 70, cx + 52, cy - 52, cx + 52, cy - 20);
                p.curveTo(cx + 52, cy + 4, cx + 30, cy + 30, cx, cy + 68);
                p.closePath();
                g.draw(p);
                g.draw(new Ellipse2D.Double(cx - 17, cy - 37, 34, 34));
            }
            case "stairs" -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(cx - 64, cy + 56);
                p.lineTo(cx - 64, cy + 20);
                p.lineTo(cx - 22, cy + 20);
                p.lineTo(cx - 22, cy - 16);
                p.lineTo(cx + 20, cy - 16);
                p.lineTo(cx + 20, cy - 52);
                p.lineTo(cx + 64, cy - 52);
                g.draw(p);
                g.draw(new Line2D.Double(cx - 64, cy + 56, cx + 64, cy + 56));
            }
            case "cap" -> {
                GeneralPath top = new GeneralPath();
                top.moveTo(cx, cy - 52);
                top.lineTo(cx + 72, cy - 18);
                top.lineTo(cx, cy + 16);
                top.lineTo(cx - 72, cy - 18);
                top.closePath();
                g.draw(top);
                GeneralPath body = new GeneralPath();
                body.moveTo(cx - 40, cy);
                body.lineTo(cx - 40, cy + 34);
                body.curveTo(cx - 40, cy + 52, cx + 40, cy + 52, cx + 40, cy + 34);
                body.lineTo(cx + 40, cy);
                g.draw(body);
                g.draw(new Line2D.Double(cx + 72, cy - 18, cx + 72, cy + 30));
            }
            case "document" -> {
                GeneralPath p = new GeneralPath();
                p.moveTo(cx - 46, cy - 66);
                p.lineTo(cx + 18, cy - 66);
                p.lineTo(cx + 50, cy - 34);
                p.lineTo(cx + 50, cy + 66);
                p.lineTo(cx - 46, cy + 66);
                p.closePath();
                g.draw(p);
                g.draw(new Line2D.Double(cx - 22, cy - 8, cx + 26, cy - 8));
                g.draw(new Line2D.Double(cx - 22, cy + 18, cx + 26, cy + 18));
                g.draw(new Line2D.Double(cx - 22, cy + 44, cx + 6, cy + 44));
            }
            case "check" -> {
                g.draw(new Ellipse2D.Double(cx - 66, cy - 66, 132, 132));
                GeneralPath p = new GeneralPath();
                p.moveTo(cx - 32, cy + 2);
                p.lineTo(cx - 8, cy + 26);
                p.lineTo(cx + 34, cy - 20);
                g.draw(p);
            }
            case "sparkle" -> {
                drawSpark(g, cx - 10, cy + 8, 52);
                drawSpark(g, cx + 46, cy - 46, 20);
            }
            case "sliders" -> {
                double[] ys = {cy - 44, cy, cy + 44};
                double[] knobs = {cx + 24, cx - 26, cx + 8};
                for (int i = 0; i < 3; i++) {
                    g.draw(new Line2D.Double(cx - 64, ys[i], cx + 64, ys[i]));
                    g.setColor(TINT);
                    g.fill(new Ellipse2D.Double(knobs[i] - 15, ys[i] - 15, 30, 30));
                    g.setColor(ACCENT);
                    g.draw(new Ellipse2D.Double(knobs[i] - 15, ys[i] - 15, 30, 30));
                }
            }
            case "target" -> {
                g.draw(new Ellipse2D.Double(cx - 66, cy - 66, 132, 132));
                g.draw(new Ellipse2D.Double(cx - 34, cy - 34, 68, 68));
                g.fill(new Ellipse2D.Double(cx - 9, cy - 9, 18, 18));
            }
            case "moon" -> {
                java.awt.geom.Area moon = new java.awt.geom.Area(new Ellipse2D.Double(cx - 64, cy - 60, 124, 124));
                moon.subtract(new java.awt.geom.Area(new Ellipse2D.Double(cx - 26, cy - 88, 120, 120)));
                g.draw(moon);
                drawSpark(g, cx + 44, cy + 30, 16);
                drawSpark(g, cx + 62, cy - 10, 9);
            }
            case "bars" -> {
                g.draw(new Line2D.Double(cx - 64, cy + 60, cx + 64, cy + 60));
                g.draw(new Line2D.Double(cx - 40, cy + 36, cx - 40, cy + 6));
                g.draw(new Line2D.Double(cx, cy + 36, cx, cy - 46));
                g.draw(new Line2D.Double(cx + 40, cy + 36, cx + 40, cy - 16));
            }
            case "list" -> {
                for (int i = -1; i <= 1; i++) {
                    double y = cy + i * 40;
                    g.fill(new Ellipse2D.Double(cx - 66, y - 8, 16, 16));
                    g.draw(new Line2D.Double(cx - 28, y, cx + 64, y));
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
