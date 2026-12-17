package com.dan.studio;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

/** Nimmt Dateien entgegen, die auf das Fenster gezogen werden; aus Ordnern die Raster darin. */
final class FileDrop extends TransferHandler {

    private static final long serialVersionUID = 1L;

    private final transient Studio studio;
    private final transient Consumer<List<File>> open;

    FileDrop(Studio studio, Consumer<List<File>> open) {
        this.studio = studio;
        this.open = open;
    }

    @Override
    public boolean canImport(TransferSupport s) {
        return s.isDrop() && s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
    }

    @Override
    public boolean importData(TransferSupport s) {
        if (!canImport(s)) {
            return false;
        }
        List<File> files = new ArrayList<>();
        try {
            for (Object o : (List<?>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor)) {
                files.add((File) o);
            }
        } catch (UnsupportedFlavorException | IOException ex) {
            return false;
        }
        // Erst das Ablegen beenden, dann öffnen: Der Explorer wartet sonst so lange
        SwingUtilities.invokeLater(() -> accept(files));
        return true;
    }

    void accept(List<File> dropped) {
        List<File> found = new ArrayList<>();
        for (File f : dropped) {
            File[] inside = f.isDirectory() ? f.listFiles(g -> Studio.isSupported(g) && !Studio.isProject(g)) : null;
            if (inside != null) {
                java.util.Arrays.sort(inside);
                found.addAll(List.of(inside));
            } else if (Studio.isSupported(f)) {
                found.add(f);
            }
        }
        if (found.isEmpty()) {
            studio.say("Darin ist weder ein GeoTIFF noch ein Projekt", Studio.Tone.ERROR);
        } else {
            open.accept(found);
        }
    }
}
