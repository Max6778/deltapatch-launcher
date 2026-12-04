package com.deltapatch.launcher;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration;

/** Isolated 7z reader. ModArchive only loads this class on Android API 26 and newer. */
final class SevenZipReader {
    private static final int MEMORY_LIMIT_KIB = 128 * 1024;
    private static final List<String> METHODS = Arrays.asList("COPY", "LZMA", "LZMA2", "BZIP2", "DEFLATE");
    private SevenZipReader() { }

    private static SevenZFile openFile(File file) throws IOException {
        return SevenZFile.builder().setFile(file).setMaxMemoryLimitKiB(MEMORY_LIMIT_KIB)
                .setTryToRecoverBrokenArchives(false).get();
    }

    static List<ModArchive.Entry> entries(File file) throws IOException {
        List<ModArchive.Entry> out = new ArrayList<>();
        try (SevenZFile z = openFile(file)) {
            SevenZArchiveEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (!e.isDirectory()) checkMethods(e);
                if (e.getName() == null) continue;
                out.add(new ModArchive.Entry(e.getName(), e.getSize(), e.isDirectory()));
            }
        } catch (IOException e) { throw explain(e); }
        return out;
    }

    static InputStream open(File file, String entryName) throws IOException {
        SevenZFile z = openFile(file);
        try {
            SevenZArchiveEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (entryName.equals(e.getName())) {
                    checkMethods(e);
                    return new InputStream() {
                        private boolean closed;
                        public int read() throws IOException { byte[] b=new byte[1]; int n=read(b,0,1); return n<0?-1:b[0]&255; }
                        public int read(byte[] b,int off,int len)throws IOException { if(closed)throw new IOException("Stream is closed"); return z.read(b,off,len); }
                        public void close()throws IOException { if(!closed){closed=true;z.close();} }
                    };
                }
            }
            throw new IOException("Archive entry is missing: " + entryName);
        } catch (IOException e) { try { z.close(); } catch (IOException ignored) { } throw explain(e); }
    }

    private static void checkMethods(SevenZArchiveEntry entry) throws IOException {
        Iterable<? extends SevenZMethodConfiguration> methods=entry.getContentMethods();
        if(methods==null)return;
        for(SevenZMethodConfiguration method:methods){String name=method.getMethod().name().toUpperCase(Locale.ROOT);if(name.contains("AES"))throw new IOException("This 7z archive is password protected. Remove the password and try again.");if(!METHODS.contains(name))throw new IOException("This 7z archive uses an unsupported compression method ("+name+"). Use Copy, LZMA, LZMA2, BZIP2, or Deflate.");}
    }

    private static IOException explain(IOException e) {
        String m=e.getMessage()==null?"":e.getMessage();
        String low=m.toLowerCase(Locale.ROOT);
        if(low.contains("password")||low.contains("encrypt"))return new IOException("This 7z archive is password protected. Remove the password and try again.",e);
        if(low.contains("memory")||low.contains("dictionary"))return new IOException("This 7z archive needs more than the supported 128 MiB decompression memory limit. Try recompressing it with a smaller dictionary.",e);
        if(low.contains("volume")||low.contains("channel")||low.contains("end header"))return new IOException("This 7z archive may be split across multiple files or incomplete. Choose a complete single-file archive.",e);
        return new IOException("Could not read this 7z archive: "+m,e);
    }
}
