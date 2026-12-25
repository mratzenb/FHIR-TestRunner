package at.hl7.testing.runner.core.ig;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the regular files of a tar stream: ustar as npm packs packages, with the long names of GNU tar
 * ({@code L} entries) and of pax ({@code path} in an {@code x} entry); enough for FHIR packages.
 */
final class Tar {

    private Tar() {
    }

    static void extract(InputStream tar, Path target) throws IOException {
        Path root = target.toAbsolutePath().normalize();
        byte[] header = new byte[512];
        String longName = null;
        while (readFully(tar, header)) {
            if (isZero(header)) {
                return;
            }
            String name = text(header, 0, 100);
            String prefix = text(header, 345, 155);
            if (!prefix.isEmpty()) {
                name = prefix + "/" + name;
            }
            if (longName != null) { // the full path from a preceding long name entry
                name = longName;
                longName = null;
            }
            long size = Long.parseLong(text(header, 124, 12).trim().isEmpty() ? "0" : text(header, 124, 12).trim(), 8);
            char type = (char) header[156];
            if (type == 'L') { // GNU long name: the name is the content
                byte[] content = tar.readNBytes((int) size);
                skip(tar, padding(size));
                longName = new String(content, StandardCharsets.UTF_8).replace("\0", "");
                continue;
            }
            if (type == 'x') { // pax header of the next entry: "<length> <key>=<value>\n" records
                byte[] content = tar.readNBytes((int) size);
                skip(tar, padding(size));
                String path = paxPath(new String(content, StandardCharsets.UTF_8));
                if (path != null) {
                    longName = path;
                }
                continue;
            }
            Path file = root.resolve(name).normalize();
            if (!file.startsWith(root)) {
                throw new IOException("The archive contains a path outside the package: " + name);
            }
            if (type == '0' || type == '\0') {
                Files.createDirectories(file.getParent());
                try (var out = Files.newOutputStream(file)) {
                    copy(tar, out, size);
                }
                skip(tar, padding(size));
            } else {
                if (type == '5') {
                    Files.createDirectories(file);
                }
                skip(tar, size + padding(size)); // links, pax headers etc. are not needed
            }
        }
    }

    /** The {@code path} record of a pax header, or {@code null}. */
    static String paxPath(String records) {
        int at = 0;
        while (at < records.length()) {
            int space = records.indexOf(' ', at);
            if (space < 0) {
                return null;
            }
            int length;
            try {
                length = Integer.parseInt(records.substring(at, space));
            } catch (NumberFormatException e) {
                return null;
            }
            // the length counts bytes; the records of FHIR packages are ASCII, so bytes and chars agree
            String record = records.substring(space + 1, Math.min(records.length(), at + length)).strip();
            if (record.startsWith("path=")) {
                return record.substring("path=".length());
            }
            at += Math.max(length, 1);
        }
        return null;
    }

    private static long padding(long size) {
        return (512 - size % 512) % 512;
    }

    private static boolean readFully(InputStream in, byte[] buffer) throws IOException {
        int read = in.readNBytes(buffer, 0, buffer.length);
        if (read == 0) {
            return false;
        }
        if (read < buffer.length) {
            throw new IOException("Truncated tar archive");
        }
        return true;
    }

    private static boolean isZero(byte[] block) {
        for (byte b : block) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }

    private static String text(byte[] header, int offset, int length) {
        int end = offset;
        while (end < offset + length && header[end] != 0) {
            end++;
        }
        return new String(header, offset, end - offset, StandardCharsets.UTF_8);
    }

    private static void copy(InputStream in, OutputStream out, long size) throws IOException {
        byte[] buffer = new byte[8192];
        long left = size;
        while (left > 0) {
            int read = in.read(buffer, 0, (int) Math.min(buffer.length, left));
            if (read < 0) {
                throw new IOException("Truncated tar archive");
            }
            out.write(buffer, 0, read);
            left -= read;
        }
    }

    private static void skip(InputStream in, long bytes) throws IOException {
        long left = bytes;
        while (left > 0) {
            long skipped = in.skip(left);
            if (skipped <= 0) {
                if (in.read() < 0) {
                    throw new IOException("Truncated tar archive");
                }
                skipped = 1;
            }
            left -= skipped;
        }
    }
}
