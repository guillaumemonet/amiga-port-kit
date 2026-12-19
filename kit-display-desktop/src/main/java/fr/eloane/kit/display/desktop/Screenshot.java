package fr.eloane.kit.display.desktop;

import static org.lwjgl.opengl.GL11.*;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.lwjgl.BufferUtils;

/** Enregistre l'image en cours de la fenêtre (PNG), pour les essais. */
final class Screenshot {

    private Screenshot() {
    }

    static void save(int width, int height, Path file) {
        ByteBuffer buf = BufferUtils.createByteBuffer(width * height * 4);
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, buf);
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = ((height - 1 - y) * width + x) * 4;
                img.setRGB(x, y, (buf.get(i) & 0xFF) << 16 | (buf.get(i + 1) & 0xFF) << 8 | buf.get(i + 2) & 0xFF);
            }
        }
        try {
            if (file.toAbsolutePath().getParent() != null) {
                Files.createDirectories(file.toAbsolutePath().getParent());
            }
            ImageIO.write(img, "png", file.toFile());
            System.out.println("Screenshot: " + file);
        } catch (IOException e) {
            System.err.println("Screenshot: " + e);
        }
    }
}
