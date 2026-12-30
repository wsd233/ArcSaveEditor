package moe.wsd.arcsave.save;

import moe.wsd.arcsave.games.GamePackage;
import moe.wsd.arcsave.io.FileIO;
import moe.wsd.arcsave.io.StorageException;
import moe.wsd.arcsave.io.StorageException.Reason;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class SaveFiles {
    private SaveFiles() {}

    static final String SAVE_MIME = "application/octet-stream";

    interface Document {
        InputStream read() throws IOException;

        OutputStream write() throws IOException;
    }

    static final class Occupied extends IOException {
        private static final long serialVersionUID = 1L;
    }

    static final class VerificationFailed extends IOException {
        private static final long serialVersionUID = 1L;

        VerificationFailed(Exception cause) {
            super(cause);
        }
    }

    static void exportNew(File staged, Document document) throws IOException {
        if (staged.length() <= 0 || staged.length() > SaveDb.MAX_FILE) throw new IOException();
        try (InputStream existing = document.read()) {
            if (existing.read() != -1) throw new Occupied();
        }
        try (InputStream source = new FileInputStream(staged);
                OutputStream output = document.write()) {
            FileIO.copy(source, output, SaveDb.MAX_FILE);
        }
        verifyExport(staged, document);
    }

    // 将回读内容写入临时文件供 SQLite 校验
    static void verifyExport(File staged, Document document) throws VerificationFailed {
        File copy = null;
        try {
            copy = File.createTempFile("export-check-", ".tmp", staged.getParentFile());
            try (InputStream input = document.read();
                    OutputStream output = new FileOutputStream(copy)) {
                FileIO.copy(input, output, SaveDb.MAX_FILE);
            }
            if (!FileIO.sha256(staged).equals(FileIO.sha256(copy)))
                throw new StorageException(Reason.VERIFY_FAILED);
            SaveDb.read(copy);
        } catch (Exception e) {
            throw new VerificationFailed(e);
        } finally {
            if (copy != null) discardTemp(copy);
        }
    }

    static String exportName(LocalDateTime time) {
        return "st3_" + TIME.format(time);
    }

    static final String IMPORT = "import";
    public static final String MERGE = "merge";
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyMMdd-HHmmss", Locale.US);
    private static final Pattern BACKUP = Pattern.compile("(.+)-[0-9]{6}-[0-9]{6}\\.st3");
    private static final String ID = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final Pattern TEMP_LOG =
            Pattern.compile(
                    "((?:baseline|backup)-" + ID + "\\.tmp|working-" + ID
                            + "\\.st3)-(?:journal|wal|shm)");

    static String source(String value) {
        return MERGE.equals(value) || GamePackage.isValid(value) ? value : IMPORT;
    }

    static String backupSource(File file) {
        Matcher match = BACKUP.matcher(file.getName());
        return match.matches() ? source(match.group(1)) : IMPORT;
    }

    static final class Backup {
        final String name, source;
        final long modified, size;

        Backup(File file) {
            name = file.getName();
            source = backupSource(file);
            modified = file.lastModified();
            size = file.length();
        }
    }

    private static boolean isBackup(File file) {
        return file.getName().endsWith(".st3")
                && Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS);
    }

    static File backupFile(File dir, String name) throws IOException {
        File file = new File(dir, name);
        if (!name.equals(file.getName()) || name.contains("\\") || !isBackup(file))
            throw new StorageException(Reason.BACKUP_UNAVAILABLE);
        return file;
    }

    static synchronized List<Backup> backups(File dir) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) throw new StorageException(Reason.BACKUP_UNAVAILABLE);
        List<Backup> result = new ArrayList<>();
        for (File file : files) if (isBackup(file)) result.add(new Backup(file));
        result.sort(
                Comparator.comparingLong((Backup backup) -> backup.modified)
                        .thenComparing(backup -> backup.name)
                        .reversed());
        return result;
    }

    static final class DeleteFailed extends IOException {
        private static final long serialVersionUID = 1L;
        final int deleted;

        DeleteFailed(int deleted, Exception cause) {
            super(cause);
            this.deleted = deleted;
        }
    }

    static synchronized void deleteBackups(File dir, List<String> names) throws IOException {
        List<File> files = new ArrayList<>();
        for (String name : names) files.add(backupFile(dir, name));
        int deleted = 0;
        try {
            for (File file : files) {
                Files.delete(file.toPath());
                deleted++;
            }
        } catch (IOException | SecurityException e) {
            throw new DeleteFailed(deleted, e);
        }
    }

    static synchronized void exportBackups(File dir, List<String> names, OutputStream out)
            throws IOException {
        if (names.isEmpty()) throw new IllegalArgumentException();
        if (names.size() == 1) {
            try (FileInputStream in = new FileInputStream(backupFile(dir, names.get(0)))) {
                FileIO.copy(in, out, SaveDb.MAX_FILE);
            }
            return;
        }
        List<File> files = new ArrayList<>();
        for (String name : names) files.add(backupFile(dir, name));
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (File file : files) {
                ZipEntry entry = new ZipEntry(file.getName());
                entry.setTime(file.lastModified());
                zip.putNextEntry(entry);
                try (FileInputStream in = new FileInputStream(file)) {
                    FileIO.copy(in, zip, SaveDb.MAX_FILE);
                }
                zip.closeEntry();
            }
        }
    }

    public static final int MIN_BACKUP_LIMIT = 10;

    static final class BackupLimitInput {
        enum Issue { MINIMUM, MAXIMUM, INTEGER }

        final Integer value;
        final Issue issue;

        private BackupLimitInput(Integer value, Issue issue) {
            this.value = value;
            this.issue = issue;
        }

        static BackupLimitInput parse(String text) {
            if (text.isEmpty()) return new BackupLimitInput(0, null);
            boolean negative = text.charAt(0) == '-';
            int start = negative ? 1 : 0;
            if (start == text.length()) return new BackupLimitInput(null, Issue.INTEGER);
            for (int i = start; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c < '0' || c > '9') return new BackupLimitInput(null, Issue.INTEGER);
            }
            if (negative) return new BackupLimitInput(null, Issue.MINIMUM);
            try {
                int limit = Integer.parseInt(text);
                return limit < MIN_BACKUP_LIMIT
                        ? new BackupLimitInput(null, Issue.MINIMUM)
                        : new BackupLimitInput(limit, null);
            } catch (NumberFormatException tooLarge) {
                return new BackupLimitInput(null, Issue.MAXIMUM);
            }
        }
    }

    // 上限为 0 表示不限数量
    static synchronized void trimBackups(File dir, int limit, File newest) throws IOException {
        if (limit <= 0) return;
        List<Backup> entries = backups(dir);
        int excess = entries.size() - limit;
        for (int i = entries.size() - 1; i >= 0 && excess > 0; i--) {
            String name = entries.get(i).name;
            if (newest != null && newest.getName().equals(name)) continue;
            Files.delete(backupFile(dir, name).toPath());
            excess--;
        }
    }

    static synchronized File publishBackup(File dir, File temp, String source, LocalDateTime time)
            throws IOException {
        String prefix = source(source) + "-";
        File dest = new File(dir, prefix + TIME.format(time) + ".st3");
        while (dest.exists()) {
            time = time.plusSeconds(1);
            dest = new File(dir, prefix + TIME.format(time) + ".st3");
        }
        Files.move(temp.toPath(), dest.toPath());
        return dest;
    }

    static synchronized File backup(
            File dir, SaveDb.Data data, String source, LocalDateTime time, int limit)
            throws IOException {
        File temp = new File(dir, "backup-" + UUID.randomUUID() + ".tmp");
        try {
            SaveDb.portable(temp, data);
            File dest = publishBackup(dir, temp, source, time);
            trimBackups(dir, limit, dest);
            return dest;
        } finally {
            discardTemp(temp);
        }
    }

    public static void discardTemp(File file) {
        file.delete();
        for (String suffix : new String[] {"-journal", "-wal", "-shm"}) {
            new File(file.getPath() + suffix).delete();
        }
    }

    public static void cleanOrphanLogs(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            Matcher match = TEMP_LOG.matcher(file.getName());
            if (match.matches()
                    && file.isFile()
                    && file.length() == 0
                    && !new File(dir, match.group(1)).exists()) {
                file.delete();
            }
        }
    }
}
