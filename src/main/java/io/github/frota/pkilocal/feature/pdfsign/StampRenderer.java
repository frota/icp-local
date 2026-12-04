package io.github.frota.pkilocal.feature.pdfsign;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import static io.github.frota.pkilocal.ui.Messages.text;

final class StampRenderer {

    static final int WIDTH = 440;
    static final int HEIGHT = 120;
    static final float ASPECT_RATIO = (float) WIDTH / HEIGHT;
    private static final int LOGO_LIMIT = 120;
    private static final int LINE_HEIGHT = 19;
    private static final int GAP_AFTER_HEADING = 4;
    private static final Font FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 14);
    private static final Font NAME_FONT = FONT.deriveFont(Font.BOLD, 15f);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ssZ");

    private StampRenderer() {
    }

    static BufferedImage defaultLogo() {
        return Assets.LOGO;
    }

    static BufferedImage render(StampName name, boolean showDocument, Instant time, String extra, BufferedImage logo) {
        var result = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = result.createGraphics();
        try {
            g.drawImage(Assets.BACKGROUND, 0, 0, null);
            int x = 2;
            if (logo != null) {
                double scale = Math.min(1, (double) LOGO_LIMIT / Math.max(logo.getWidth(), logo.getHeight()));
                int width = Math.max(1, (int) Math.round(logo.getWidth() * scale));
                int height = Math.max(1, (int) Math.round(logo.getHeight() * scale));
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.drawImage(logo, 0, (HEIGHT - height) / 2, width, height, null);
                x += width;
            }

            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.BLACK);
            g.setFont(FONT);
            int y = 20;
            g.drawString(text("pdf.stamp.heading"), x, y);
            g.setFont(NAME_FONT);
            y += LINE_HEIGHT + GAP_AFTER_HEADING;
            g.drawString(name.display(showDocument), x, y);
            g.setFont(FONT);
            if (!name.civilName().isEmpty()) {
                y += LINE_HEIGHT;
                g.drawString(text("pdf.stamp.civilName", name.civilName()), x, y);
            }
            y += LINE_HEIGHT;
            g.drawString(text("pdf.stamp.date", DATE.withZone(ZoneId.systemDefault()).format(time)), x, y);
            var lines = extra.lines().iterator();
            while (y + LINE_HEIGHT < HEIGHT + g.getFontMetrics().getAscent() && lines.hasNext()) {
                y += LINE_HEIGHT;
                g.drawString(lines.next(), x, y);
            }
            return result;
        } finally {
            g.dispose();
        }
    }

    private static final class Assets {
        private static final BufferedImage BACKGROUND = load("stamp-background.png");
        private static final BufferedImage LOGO = load("stamp-logo.png");

        private static BufferedImage load(String file) {
            try (var input = StampRenderer.class.getResourceAsStream("/io/github/frota/pkilocal/pdfsign/" + file)) {
                if (input == null)
                    throw new IOException("Missing stamp resource " + file);
                BufferedImage image = ImageIO.read(input);
                if (image == null)
                    throw new IOException("Invalid stamp resource " + file);
                return image;
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
    }
}
