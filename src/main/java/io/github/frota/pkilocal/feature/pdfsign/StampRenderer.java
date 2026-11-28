package io.github.frota.pkilocal.feature.pdfsign;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static io.github.frota.pkilocal.ui.Messages.text;

/** Shared raster composition keeps the preview and the PDF appearance identical, including Unicode text. */
final class StampRenderer {

    private StampRenderer() {
    }

    static BufferedImage render(float width, float height, String holder, Instant time, String extra, BufferedImage image) {
        if (!Float.isFinite(width) || !Float.isFinite(height) || width < 100 || height < 48 || width > 2000 || height > 2000)
            throw new IllegalArgumentException("pdf.error.stampSize");
        int scale = 2;
        var result = new BufferedImage((int) Math.ceil(width * scale), (int) Math.ceil(height * scale), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = result.createGraphics();
        try {
            g.scale(scale, scale);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, (int) Math.ceil(width), (int) Math.ceil(height));
            g.setColor(new Color(90, 90, 90));
            g.drawRect(0, 0, (int) width - 1, (int) height - 1);
            float left = 8;
            if (image != null) {
                float boxWidth = width * .28f;
                float ratio = Math.min(boxWidth / image.getWidth(), (height - 16) / image.getHeight());
                int iw = Math.max(1, Math.round(image.getWidth() * ratio));
                int ih = Math.max(1, Math.round(image.getHeight() * ratio));
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.drawImage(image, 8 + Math.round((boxWidth - iw) / 2), Math.round((height - ih) / 2), iw, ih, null);
                left += boxWidth + 8;
            }
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 9));
            FontMetrics metrics = g.getFontMetrics();
            float available = width - left - 8;
            String date = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss XXX").withZone(ZoneId.systemDefault()).format(time);
            String content = text("pdf.stamp.signedBy", holder) + "\n" + date + (extra.isBlank() ? "" : "\n" + extra);
            List<String> lines = wrap(content, metrics, available);
            if (lines.size() * metrics.getHeight() > height - 16)
                throw new IllegalArgumentException("pdf.error.stampOverflow");
            g.setColor(Color.BLACK);
            int y = 8 + metrics.getAscent();
            for (String line : lines) {
                g.drawString(line, left, y);
                y += metrics.getHeight();
            }
            return result;
        } finally {
            g.dispose();
        }
    }

    private static List<String> wrap(String content, FontMetrics metrics, float width) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : content.split("\\R", -1)) {
            StringBuilder line = new StringBuilder();
            for (String word : paragraph.split(" ", -1)) {
                String candidate = line.isEmpty() ? word : line + " " + word;
                if (metrics.stringWidth(candidate) <= width) {
                    line.setLength(0);
                    line.append(candidate);
                    continue;
                }
                if (!line.isEmpty()) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                for (int offset = 0; offset < word.length();) {
                    int cp = word.codePointAt(offset);
                    String character = new String(Character.toChars(cp));
                    if (metrics.stringWidth(line + character) > width) {
                        if (line.isEmpty())
                            throw new IllegalArgumentException("pdf.error.stampOverflow");
                        lines.add(line.toString());
                        line.setLength(0);
                    }
                    line.append(character);
                    offset += Character.charCount(cp);
                }
            }
            lines.add(line.toString());
        }
        return lines;
    }

}
