package io.github.frota.pkilocal.ui;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;

/** Opens a directory with the operating system's default file manager. */
public final class DirectoryOpener {

    @FunctionalInterface
    interface OpenCommand {

        void open(Path directory) throws IOException;

    }

    private final BooleanSupplier supported;
    private final OpenCommand command;

    public DirectoryOpener() {
        this(() -> Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN),
                path -> Desktop.getDesktop().open(path.toFile()));
    }

    DirectoryOpener(BooleanSupplier supported, OpenCommand command) {
        this.supported = supported;
        this.command = command;
    }

    public void open(Path directory) throws IOException {
        if (!Files.isDirectory(directory))
            throw new IOException("Certificate directory does not exist: " + directory);
        if (!supported.getAsBoolean())
            throw new IOException("Opening directories is not supported on this system");
        command.open(directory);
    }

}
