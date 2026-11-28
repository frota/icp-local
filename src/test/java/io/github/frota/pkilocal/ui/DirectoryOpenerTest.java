package io.github.frota.pkilocal.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DirectoryOpenerTest {

    @TempDir
    Path directory;

    @Test
    void opensExactDirectoryIncludingSpacesAndUnicode() throws Exception {
        Path certificate = Files.createDirectory(directory.resolve("Certificado São Paulo"));
        AtomicReference<Path> opened = new AtomicReference<>();
        new DirectoryOpener(() -> true, opened::set).open(certificate);
        assertEquals(certificate, opened.get());
    }

    @Test
    void rejectsMissingDirectoryWithoutCreatingIt() {
        Path missing = directory.resolve("missing");
        var opener = new DirectoryOpener(() -> true, path -> fail("Unexpected open"));
        assertThrows(IOException.class, () -> opener.open(missing));
        assertFalse(Files.exists(missing));
    }

    @Test
    void rejectsFilesAndUnsupportedSystems() throws Exception {
        var opener = new DirectoryOpener(() -> false, path -> fail("Unexpected open"));
        assertThrows(IOException.class, () -> opener.open(directory));
        Path file = Files.createFile(directory.resolve("certificate.pem"));
        assertThrows(IOException.class, () -> opener.open(file));
    }

    @Test
    void propagatesFileManagerFailure() {
        IOException failure = new IOException("File manager failed");
        var opener = new DirectoryOpener(() -> true, path -> {
            throw failure;
        });
        assertSame(failure, assertThrows(IOException.class, () -> opener.open(directory)));
    }

}
