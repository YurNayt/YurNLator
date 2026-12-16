package com.winlator.cmod.core;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Only known Cross86 files are written, never paths supplied by an archive. */
public final class Cross86Import {
    private static final List<String> NAMES = Arrays.asList(
            "cross86-arm64ec.dll", "cross86-wow64.dll", "cross86-cache-service.exe");
    private static final int MAX_FILE = 64 * 1024 * 1024;
    private static final int MAX_TOTAL = 512 * 1024 * 1024;


    public interface Source {
        InputStream open() throws IOException;
    }

    private final Path staging;
    private String parent;
    private int entries;
    private int remaining = MAX_TOTAL;
    private final byte[] buffer = new byte[32768];

    private Cross86Import(Path staging) {
        this.staging = staging;
    }

    public static boolean isComponent(String name) {
        return NAMES.contains(name.toLowerCase(Locale.ROOT));
    }

    public static boolean local(String id) {
        return id != null && id.matches("local-[0-9a-f]{16}");
    }

    static boolean complete(Path dir) {
        for (String name : NAMES) {
            if (!Files.isRegularFile(dir.resolve(name), NOFOLLOW_LINKS)) return false;
        }
        return true;
    }

    public static String install(Path root, List<String> names, List<Source> files) throws IOException {
        if (names.size() != files.size() || (files.size() != 1 && files.size() != 3))
            throw new IOException("Expected one archive or three files");
        Files.createDirectories(root);
        Path staging = Files.createTempDirectory(root, ".import-");
        try {
            Cross86Import request = new Cross86Import(staging);
            for (int i = 0; i < files.size(); i++) {
                try (BufferedInputStream in = new BufferedInputStream(files.get(i).open())) {
                    if (files.size() == 1) request.archive(in);
                    else request.entry(names.get(i), in);
                }
            }
            if (!complete(staging)) throw new IOException("Incomplete Cross86");
            String id = fingerprint(staging);
            Path dest = root.resolve(id);
            if (!complete(dest)) Files.move(staging, dest, StandardCopyOption.ATOMIC_MOVE);
            return id;
        } finally {
            for (String name : NAMES) Files.deleteIfExists(staging.resolve(name));
            Files.deleteIfExists(staging);
        }
    }

    private void archive(BufferedInputStream in) throws IOException {
        in.mark(2);
        int signature = (in.read() << 8) | in.read();
        in.reset();
        if (signature == 0x504b) {
            try (ZipInputStream zip = new ZipInputStream(in)) {
                ZipEntry item;
                while ((item = zip.getNextEntry()) != null) entry(item.getName(), zip);
            }
        } else if (signature == 0x1f8b) {
            try (TarArchiveInputStream tar = new TarArchiveInputStream(new GZIPInputStream(in))) {
                TarArchiveEntry item;
                while ((item = tar.getNextTarEntry()) != null) {
                    if (item.isFile() && !item.isSymbolicLink() && !item.isLink()) entry(item.getName(), tar);
                }
            }
        } else throw new IOException("Expected tar.gz or zip");
    }

    private void entry(String path, InputStream in) throws IOException {
        if (++entries > 10000) throw new IOException("Too many entries");
        String normalized = path.replace('\\', '/');
        int split = normalized.lastIndexOf('/') + 1;
        String name = normalized.substring(split).toLowerCase(Locale.ROOT);
        boolean wanted = NAMES.contains(name);
        if (wanted) {
            String folder = normalized.substring(0, split);
            if (parent != null && !parent.equals(folder)) throw new IOException("Mixed Cross86 folders");
            parent = folder;
        }
        try (OutputStream out = wanted ? Files.newOutputStream(staging.resolve(name),
                java.nio.file.StandardOpenOption.CREATE_NEW) : null) {
            int size = 0;
            int n;
            while ((n = in.read(buffer)) != -1) {
                remaining -= n;
                size += n;
                if (remaining < 0 || (wanted && size > MAX_FILE)) throw new IOException("Import too large");
                if (wanted) out.write(buffer, 0, n);
            }
        }
    }

    private static String fingerprint(Path dir) throws IOException {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            byte[] data = new byte[32768];
            for (String name : NAMES) {
                Path file = dir.resolve(name);
                try (java.io.RandomAccessFile pe = new java.io.RandomAccessFile(file.toFile(), "r")) {
                    if (pe.readUnsignedShort() != 0x4d5a) throw new IOException("Missing MZ");
                    pe.seek(60);
                    long offset = Integer.toUnsignedLong(Integer.reverseBytes(pe.readInt()));
                    pe.seek(offset);
                    if (pe.readInt() != 0x50450000) throw new IOException("Missing PE");
                    int machine = Short.reverseBytes(pe.readShort()) & 0xffff;
                    pe.seek(offset + 22);
                    boolean dll = (Short.reverseBytes(pe.readShort()) & 0x2000) != 0;
                    if ((machine != 0xaa64 && machine != 0xa641 && machine != 0xa64e)
                            || dll != name.endsWith(".dll") || Short.reverseBytes(pe.readShort()) != 0x20b)
                        throw new IOException("Unexpected PE architecture or type");
                    hash.update(java.nio.ByteBuffer.allocate(8).putLong(pe.length()).array());
                    pe.seek(0);
                    int n;
                    while ((n = pe.read(data)) != -1) hash.update(data, 0, n);
                }
            }
            StringBuilder id = new StringBuilder("local-");
            for (byte b : Arrays.copyOf(hash.digest(), 8)) id.append(String.format(Locale.ROOT, "%02x", b & 255));
            return id.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
