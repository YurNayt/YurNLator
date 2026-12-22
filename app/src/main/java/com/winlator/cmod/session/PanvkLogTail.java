package com.winlator.cmod.session;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.HashSet;

/** Recover diagnostic lines lost when a session stops a buffered logcat -f writer. */
final class PanvkLogTail {
    private static final int LIMIT = 64 * 1024;
    private static final int ROTATE = 1024 * 1024;

    private PanvkLogTail() {}

    static void recover(File file, BufferedReader input) throws IOException {
        ArrayDeque<String> tail = new ArrayDeque<>();
        int bytes = 0;
        for (String line; (line = input.readLine()) != null;) {
            if (!(line.contains(" E MESA") || line.contains(" E GED")
                    || line.contains(" F MESA") || line.contains(" F GED"))) continue;
            bytes += line.getBytes(StandardCharsets.UTF_8).length + 1;
            tail.addLast(line);
            while (bytes > LIMIT) bytes -= tail.removeFirst().getBytes(StandardCharsets.UTF_8).length + 1;
        }
        if (tail.isEmpty() || !file.isFile()) return;

        HashSet<String> seen = new HashSet<>();
        boolean newline;
        try (RandomAccessFile log = new RandomAccessFile(file, "r")) {
            int length = (int) Math.min(log.length(), ROTATE);
            log.seek(log.length() - length);
            byte[] data = new byte[length];
            log.readFully(data);
            String[] lines = new String(data, StandardCharsets.UTF_8).split("\n", -1);
            for (int i = 0; i + 1 < lines.length; ++i) seen.add(lines[i]);
            newline = length > 0 && data[length - 1] != '\n';
        }
        StringBuilder extra = new StringBuilder();
        for (String line : tail)
            if (seen.add(line)) extra.append(line).append('\n');
        if (extra.length() == 0) return;
        byte[] data = extra.toString().getBytes(StandardCharsets.UTF_8);
        if (file.length() + data.length + 1 > ROTATE) {
            File previous = new File(file.getPath() + ".1");
            if (!file.renameTo(previous)) return;
            newline = false;
        }
        try (RandomAccessFile log = new RandomAccessFile(file, "rw")) {
            log.seek(log.length());
            if (newline) log.write('\n');
            log.write(data);
        }
    }
}
