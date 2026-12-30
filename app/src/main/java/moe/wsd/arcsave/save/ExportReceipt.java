package moe.wsd.arcsave.save;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Set;

final class ExportReceipt {
    interface Directory {
        Set<String> names() throws IOException;

        Output create(String name) throws IOException;
    }

    interface Output extends SaveFiles.Document {
        String name() throws IOException;

        boolean supportsRename();

        Output rename(String name) throws IOException;

        void discard();
    }

    static final class WrongName extends IOException {
        private static final long serialVersionUID = 1L;
        final String actual;

        WrongName(String actual) {
            this.actual = actual;
        }
    }

    final String name;

    private ExportReceipt(String name) {
        this.name = name;
    }

    private static String available(Directory dir, LocalDateTime time) throws IOException {
        Set<String> existing = dir.names();
        while (existing.contains(SaveFiles.exportName(time))) time = time.plusSeconds(1);
        return SaveFiles.exportName(time);
    }

    static synchronized ExportReceipt publish(File staged, Directory dir, LocalDateTime time)
            throws IOException {
        String expected = available(dir, time);
        Output file = dir.create(expected);
        try {
            String actual = file.name();
            boolean rename = !expected.equals(actual);
            if (rename && !file.supportsRename()) throw new WrongName(actual);
            SaveFiles.exportNew(staged, file);
            if (rename) {
                // 可能出现同名文件
                expected = available(dir, time);
                file = file.rename(expected);
                SaveFiles.verifyExport(staged, file);
            }
            actual = file.name();
            if (!expected.equals(actual)) throw new WrongName(actual);
            return new ExportReceipt(actual);
        } catch (SaveFiles.Occupied e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            file.discard();
            throw e;
        }
    }
}
