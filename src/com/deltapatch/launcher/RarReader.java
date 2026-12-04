package com.deltapatch.launcher;

import com.github.junrar.Archive;
import com.github.junrar.ArchiveOptions;
import com.github.junrar.exception.RarException;
import com.github.junrar.rarfile.FileHeader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Isolated RAR reader; only loaded when a RAR archive is selected. */
final class RarReader {
    private static final long MAX_DICTIONARY_BYTES = 128L * 1024 * 1024;
    private RarReader() { }

    static List<ModArchive.Entry> entries(File file) throws IOException {
        List<ModArchive.Entry> result = new ArrayList<>();
        try (Archive archive = openArchive(file)) {
            for (FileHeader header : archive.getFileHeaders()) {
                if (header.isSplitBefore() || header.isSplitAfter()) {
                    throw new IOException("This RAR is split across multiple files. Choose a single-volume RAR archive.");
                }
                if (header.isEncrypted()) {
                    throw new IOException("This RAR is password protected. Remove its password and try again.");
                }
                result.add(new ModArchive.Entry(header.getFileName(), header.getFullUnpackSize(), header.isDirectory()));
            }
        } catch (IOException e) {
            throw explain(e);
        }
        return result;
    }

    static InputStream open(File file, String entryName) throws IOException {
        Archive archive = openArchive(file);
        try {
            for (FileHeader header : archive.getFileHeaders()) {
                if (!entryName.equals(header.getFileName())) continue;
                if (header.isSplitBefore() || header.isSplitAfter()) {
                    throw new IOException("This RAR is split across multiple files.");
                }
                if (header.isEncrypted()) {
                    throw new IOException("This RAR is password protected.");
                }
                InputStream stream = archive.getInputStream(header);
                return new java.io.FilterInputStream(stream) {
                    @Override public void close() throws IOException {
                        try { super.close(); } finally { archive.close(); }
                    }
                };
            }
            throw new IOException("Archive entry is missing: " + entryName);
        } catch (IOException e) {
            try { archive.close(); } catch (IOException ignored) { }
            throw explain(e);
        }
    }

    private static Archive openArchive(File file) throws IOException {
        ArchiveOptions options = ArchiveOptions.builder().maxDictionarySize(MAX_DICTIONARY_BYTES).build();
        try {
            return new Archive(file, options);
        } catch (RarException e) {
            throw explain(e);
        }
    }

    private static IOException explain(Exception error) {
        String message = error.getMessage() == null ? "" : error.getMessage();
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("password") || lower.contains("encrypt")) {
            return new IOException("This RAR is password protected. Remove the password and try again.", error);
        }
        if (lower.contains("volume") || lower.contains("split")) {
            return new IOException("This RAR is split across multiple files. Choose a single-volume RAR archive.", error);
        }
        if (lower.contains("dictionary") || lower.contains("memory")) {
            return new IOException("This RAR needs more than the supported 128 MiB dictionary limit. Recompress it with a smaller dictionary.", error);
        }
        return new IOException("Could not read this RAR archive: " + message, error);
    }
}
