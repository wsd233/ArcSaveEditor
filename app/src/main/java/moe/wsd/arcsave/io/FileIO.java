package moe.wsd.arcsave.io;

import moe.wsd.arcsave.io.StorageException.Reason;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.LongConsumer;

public final class FileIO {
    private FileIO() {}

    public static void copy(InputStream from, OutputStream to, long limit) throws IOException {
        copy(from, to, limit, null);
    }

    public static void copy(InputStream from, OutputStream to, long limit, LongConsumer progress)
            throws IOException {
        byte[] buffer = new byte[16384];
        long total = 0;
        int count;
        while ((count = from.read(buffer)) != -1) {
            total += count;
            if (total > limit) throw new StorageException(Reason.FILE_TOO_LARGE);
            to.write(buffer, 0, count);
            if (progress != null) progress.accept(total);
        }
    }

    public static void copy(File source, File destination, long limit) throws IOException {
        try (InputStream input = new FileInputStream(source);
                OutputStream output = new FileOutputStream(destination)) {
            copy(input, output, limit);
            output.flush();
        }
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sha256(String text) {
        return hex(digest().digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    public static String sha256(File file) throws IOException {
        try (InputStream input = new FileInputStream(file)) {
            return sha256(input, Long.MAX_VALUE);
        }
    }

    public static String sha256(InputStream input, long limit) throws IOException {
        MessageDigest digest = digest();
        byte[] buffer = new byte[16384];
        int count;
        while ((count = input.read(buffer)) != -1) {
            limit -= count;
            if (limit < 0) throw new StorageException(Reason.FILE_TOO_LARGE);
            digest.update(buffer, 0, count);
        }
        return hex(digest.digest());
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            result.append(Character.forDigit((value & 255) >>> 4, 16));
            result.append(Character.forDigit(value & 15, 16));
        }
        return result.toString();
    }
}
