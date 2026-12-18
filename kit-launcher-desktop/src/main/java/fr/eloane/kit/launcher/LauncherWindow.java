package fr.eloane.kit.launcher;

import java.awt.Point;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.KeyStroke;
import javax.swing.TransferHandler;
import javax.swing.WindowConstants;

/**
 * Fenêtre sans bordure du lanceur. Elle affiche tour à tour le {@link SplashPanel} et le
 * {@link MissingPanel}, se déplace à la souris et accepte le dépôt de fichiers.
 */
final class LauncherWindow extends JFrame {

    private static final long serialVersionUID = 1L;

    private Point dragFrom;

    LauncherWindow(String title, Runnable onClose, Consumer<List<Path>> onDrop) {
        super(title);
        setUndecorated(true);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setBackground(Theme.BACKGROUND);
        if (Theme.logo() != null) {
            setIconImage(Theme.logo());
        }
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                onClose.run();
            }
        });

        MouseAdapter drag = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragFrom = e.getPoint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragFrom != null) {
                    Point p = getLocation();
                    setLocation(p.x + e.getX() - dragFrom.x, p.y + e.getY() - dragFrom.y);
                }
            }
        };
        getRootPane().addMouseListener(drag);
        getRootPane().addMouseMotionListener(drag);
        getRootPane().registerKeyboardAction(e -> onClose.run(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

        getRootPane().setTransferHandler(new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean canImport(TransferSupport s) {
                return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override
            public boolean importData(TransferSupport s) {
                try {
                    @SuppressWarnings("unchecked")
                    List<File> files = (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    onDrop.accept(files.stream().map(File::toPath).toList());
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        });
    }

    /** Affiche un écran et recentre la fenêtre à sa taille. */
    void show(JComponent panel) {
        setContentPane(panel);
        panel.addMouseListener(dragListener());
        panel.addMouseMotionListener(dragListener());
        pack();
        setLocationRelativeTo(null);
        if (!isVisible()) {
            setVisible(true);
        }
        toFront();
        panel.revalidate();
        panel.repaint();
    }

    private MouseAdapter dragListener() {
        return new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragFrom = e.getPoint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragFrom != null) {
                    Point p = getLocation();
                    setLocation(p.x + e.getX() - dragFrom.x, p.y + e.getY() - dragFrom.y);
                }
            }
        };
    }
}
