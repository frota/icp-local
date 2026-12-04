package io.github.frota.pkilocal.feature.pdfsign;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;

import static io.github.frota.pkilocal.ui.Messages.text;

/** Mouse coordinates are converted to page points; zoom never changes the stored rectangle. */
final class PdfPreviewPanel extends JPanel {

    private PdfSigningService.PagePreview page;
    private BufferedImage stampImage;
    private boolean visibleStamp, resizing;
    private float x = 20, y = 20, width = 260;
    private Point pressed;
    private float startX, startY, startW;

    PdfPreviewPanel() {
        setName("pdf.preview");
        setBackground(new Color(100, 100, 100));
        setPreferredSize(new Dimension(540, 480));
        var mouse = new MouseAdapter() {

            @Override
            public void mousePressed(MouseEvent event) {
                if (!isEnabled() || page == null || !visibleStamp)
                    return;
                Rectangle rect = rectangle();
                if (!rect.contains(event.getPoint()))
                    return;
                pressed = event.getPoint();
                resizing = event.getX() >= rect.x + rect.width - 14 && event.getY() >= rect.y + rect.height - 14;
                startX = x;
                startY = y;
                startW = width;
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (pressed == null || page == null || !isEnabled())
                    return;
                float dx = (event.getX() - pressed.x) / scaleX();
                float dy = (event.getY() - pressed.y) / scaleY();
                if (resizing) {
                    float maxWidth = Math.min(page.width() - x, (page.height() - y) * StampRenderer.ASPECT_RATIO);
                    // Project movement along the resize diagonal so vertical drags scale the stamp too.
                    float slope = 1 / StampRenderer.ASPECT_RATIO;
                    float delta = (dx + dy * slope) / (1 + slope * slope);
                    width = Math.max(Math.min(100, maxWidth), Math.min(maxWidth, startW + delta));
                } else {
                    x = Math.max(0, Math.min(page.width() - width, startX + dx));
                    y = Math.max(0, Math.min(page.height() - height(), startY + dy));
                }
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                pressed = null;
            }

            @Override
            public void mouseMoved(MouseEvent event) {
                setCursor(Cursor.getPredefinedCursor(visibleStamp && page != null && rectangle().contains(event.getPoint())
                        ? Cursor.MOVE_CURSOR : Cursor.DEFAULT_CURSOR));
            }

        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private float height() {
        return width / StampRenderer.ASPECT_RATIO;
    }

    void showPage(PdfSigningService.PagePreview preview) {
        page = preview;
        if (page != null) {
            width = Math.min(width, Math.min(page.width(), page.height() * StampRenderer.ASPECT_RATIO));
            x = Math.max(0, Math.min(x, page.width() - width));
            y = Math.max(0, Math.min(y, page.height() - height()));
            setPreferredSize(new Dimension(page.image().getWidth() + 24, page.image().getHeight() + 24));
        }
        revalidate();
        repaint();
    }

    boolean hasPage() {
        return page != null;
    }

    void appearance(boolean visible, BufferedImage image) {
        visibleStamp = visible;
        stampImage = image;
        repaint();
    }

    PdfSigningService.Stamp stamp(int pageIndex, String extra, BufferedImage image, boolean showDocument) {
        return new PdfSigningService.Stamp(pageIndex, x, y, width, extra, image, showDocument);
    }

    private float scaleX() {
        return page.image().getWidth() / page.width();
    }

    private float scaleY() {
        return page.image().getHeight() / page.height();
    }

    private Rectangle rectangle() {
        return new Rectangle(12 + Math.round(x * scaleX()), 12 + Math.round(y * scaleY()),
                Math.max(1, Math.round(width * scaleX())), Math.max(1, Math.round(height() * scaleY())));
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            if (page == null) {
                g.setColor(Color.WHITE);
                g.drawString(text("pdf.preview.empty"), 24, 40);
                return;
            }
            g.drawImage(page.image(), 12, 12, null);
            if (visibleStamp) {
                Rectangle rect = rectangle();
                if (stampImage != null) {
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g.drawImage(stampImage, rect.x, rect.y, rect.width, rect.height, null);
                }
                g.setColor(new Color(0, 110, 220));
                g.setStroke(new BasicStroke(2));
                g.draw(rect);
                g.fillRect(rect.x + rect.width - 9, rect.y + rect.height - 9, 9, 9);
            }
        } finally {
            g.dispose();
        }
    }

}
