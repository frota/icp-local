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
    private String stampError;
    private boolean visibleStamp, resizing;
    private float x = 20, y = 20, width = 260, height = 96;
    private Point pressed;
    private float startX, startY, startW, startH;
    private Runnable resized = () -> {
    };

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
                startH = height;
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (pressed == null || page == null || !isEnabled())
                    return;
                float dx = (event.getX() - pressed.x) / scaleX();
                float dy = (event.getY() - pressed.y) / scaleY();
                if (resizing) {
                    width = Math.max(Math.min(100, page.width() - x), Math.min(2000, Math.min(page.width() - x, startW + dx)));
                    height = Math.max(Math.min(48, page.height() - y), Math.min(2000, Math.min(page.height() - y, startH + dy)));
                    resized.run();
                } else {
                    x = Math.max(0, Math.min(page.width() - width, startX + dx));
                    y = Math.max(0, Math.min(page.height() - height, startY + dy));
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

    void onResize(Runnable callback) {
        resized = callback;
    }

    void showPage(PdfSigningService.PagePreview preview) {
        page = preview;
        if (page != null) {
            width = Math.min(width, page.width());
            height = Math.min(height, page.height());
            x = Math.max(0, Math.min(x, page.width() - width));
            y = Math.max(0, Math.min(y, page.height() - height));
            setPreferredSize(new Dimension(page.image().getWidth() + 24, page.image().getHeight() + 24));
        }
        revalidate();
        repaint();
    }

    boolean hasPage() {
        return page != null;
    }

    void appearance(boolean visible, BufferedImage image, String error) {
        visibleStamp = visible;
        stampImage = image;
        stampError = error;
        repaint();
    }

    PdfSigningService.Stamp stamp(int pageIndex, String extra, BufferedImage image) {
        return new PdfSigningService.Stamp(pageIndex, x, y, width, height, extra, image);
    }

    private float scaleX() {
        return page.image().getWidth() / page.width();
    }

    private float scaleY() {
        return page.image().getHeight() / page.height();
    }

    private Rectangle rectangle() {
        return new Rectangle(12 + Math.round(x * scaleX()), 12 + Math.round(y * scaleY()),
                Math.max(1, Math.round(width * scaleX())), Math.max(1, Math.round(height * scaleY())));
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
                if (stampImage != null)
                    g.drawImage(stampImage, rect.x, rect.y, rect.width, rect.height, null);
                g.setColor(stampError == null ? new Color(0, 110, 220) : Color.RED);
                g.setStroke(new BasicStroke(2));
                g.draw(rect);
                g.fillRect(rect.x + rect.width - 9, rect.y + rect.height - 9, 9, 9);
            }
        } finally {
            g.dispose();
        }
    }

}
