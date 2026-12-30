package moe.wsd.arcsave.save;

import static moe.wsd.arcsave.scores.SaveModel.*;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import moe.wsd.arcsave.io.StorageException;
import moe.wsd.arcsave.io.StorageException.Reason;

import java.io.*;
import java.util.*;

public final class SaveDb {
    private SaveDb() {}

    static final String[] SCORE = {
        "id",
        "version",
        "score",
        "shinyPerfectCount",
        "perfectCount",
        "nearCount",
        "missCount",
        "date",
        "songId",
        "songDifficulty",
        "modifier",
        "health",
        "ct"
    };
    static final String[] CLEAR = {"id", "songId", "songDifficulty", "clearType", "ct"};
    public static final long MAX_FILE = 32L * 1024 * 1024;
    static final int MAX_ROWS = 50000;

    public static final class Data {
        public final LinkedHashMap<String, Row> rows;
        public final long schemaVersion;

        public Data(LinkedHashMap<String, Row> rows, long version) {
            this.rows = rows;
            schemaVersion = version;
        }

        boolean sameScores(Data other) {
            if (other == null
                    || schemaVersion != other.schemaVersion
                    || rows.size() != other.rows.size()) return false;
            for (Row row : rows.values()) if (!row.same(other.rows.get(row.key()))) return false;
            return true;
        }
    }

    enum Refresh {
        USE_GAME,
        KEEP_EDITS,
        BACKUP_EDITS
    }

    static Refresh refresh(Data previous, Data working, Data game) {
        if (working.sameScores(game) || working.sameScores(previous)) return Refresh.USE_GAME;
        if (game.sameScores(previous)) return Refresh.KEEP_EDITS;
        return Refresh.BACKUP_EDITS;
    }

    public static void checkFile(File file) throws IOException {
        if (file.length() > MAX_FILE) throw new StorageException(Reason.FILE_TOO_LARGE);
        if (file.length() < 100) throw new StorageException(Reason.INVALID_SAVE);
        try (InputStream input = new FileInputStream(file)) {
            byte[] header = new byte[16];
            if (input.read(header) != 16
                    || !Arrays.equals(header, "SQLite format 3\0".getBytes("US-ASCII")))
                throw new StorageException(Reason.INVALID_SAVE);
        }
    }

    private static void requireColumns(SQLiteDatabase db, String table, String[] fields)
            throws IOException {
        Set<String> names = new HashSet<>();
        try (Cursor cursor = db.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            while (cursor.moveToNext()) names.add(cursor.getString(1));
        }
        if (!names.equals(new HashSet<>(Arrays.asList(fields))))
            throw new StorageException(Reason.UNSUPPORTED_SCHEMA);
    }

    static void validateSchema(SQLiteDatabase db) throws IOException {
        try (Cursor cursor = db.rawQuery("PRAGMA quick_check", null)) {
            if (!cursor.moveToFirst() || !"ok".equals(cursor.getString(0)))
                throw new StorageException(Reason.INVALID_SAVE);
        }
        try (Cursor cursor =
                db.rawQuery(
                        "SELECT count(*) FROM sqlite_master WHERE type IN ('trigger','view') "
                                + "OR (type='table' AND name IN "
                                + "('scores','cleartypes','schemaversion') AND upper(sql) LIKE "
                                + "'%VIRTUAL TABLE%')",
                        null)) {
            if (cursor.moveToFirst() && cursor.getLong(0) > 0)
                throw new StorageException(Reason.UNSUPPORTED_SCHEMA);
        }
        requireColumns(db, "scores", SCORE);
        requireColumns(db, "cleartypes", CLEAR);
        requireColumns(db, "schemaversion", new String[] {"appliedVersion"});
    }

    public static Data read(File file) throws IOException {
        checkFile(file);
        try (SQLiteDatabase db =
                SQLiteDatabase.openDatabase(
                        file.getPath(),
                        null,
                        SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
            validateSchema(db);
            long version;
            try (Cursor cursor = db.rawQuery("SELECT appliedVersion FROM schemaversion", null)) {
                if (!cursor.moveToFirst()) throw new StorageException(Reason.INVALID_VERSION);
                version = cursor.getLong(0);
                if (cursor.moveToNext() || version < 0)
                    throw new StorageException(Reason.INVALID_VERSION);
            }
            LinkedHashMap<String, Row> rows = new LinkedHashMap<>();
            try (Cursor cursor =
                    db.rawQuery(
                            "SELECT "
                                    + String.join(",", SCORE)
                                    + " FROM scores ORDER BY songId,songDifficulty",
                            null)) {
                int idColumn = cursor.getColumnIndexOrThrow("id");
                int versionColumn = cursor.getColumnIndexOrThrow("version");
                int scoreColumn = cursor.getColumnIndexOrThrow("score");
                int shinyPerfectCountColumn = cursor.getColumnIndexOrThrow("shinyPerfectCount");
                int perfectCountColumn = cursor.getColumnIndexOrThrow("perfectCount");
                int nearCountColumn = cursor.getColumnIndexOrThrow("nearCount");
                int missCountColumn = cursor.getColumnIndexOrThrow("missCount");
                int dateColumn = cursor.getColumnIndexOrThrow("date");
                int songIdColumn = cursor.getColumnIndexOrThrow("songId");
                int songDifficultyColumn = cursor.getColumnIndexOrThrow("songDifficulty");
                int modifierColumn = cursor.getColumnIndexOrThrow("modifier");
                int healthColumn = cursor.getColumnIndexOrThrow("health");
                int ctColumn = cursor.getColumnIndexOrThrow("ct");
                while (cursor.moveToNext()) {
                    if (rows.size() >= MAX_ROWS)
                        throw new StorageException(Reason.TOO_MANY_SCORES, MAX_ROWS);
                    for (int i = 0; i < SCORE.length; i++)
                        if (cursor.isNull(i)) throw new StorageException(Reason.INVALID_SCORE);
                    Row row = new Row();
                    row.id = cursor.getLong(idColumn);
                    row.version = cursor.getLong(versionColumn);
                    row.score = cursor.getLong(scoreColumn);
                    row.shiny = cursor.getLong(shinyPerfectCountColumn);
                    row.pure = cursor.getLong(perfectCountColumn);
                    row.far = cursor.getLong(nearCountColumn);
                    row.lost = cursor.getLong(missCountColumn);
                    row.date = cursor.getLong(dateColumn);
                    row.song = cursor.getString(songIdColumn);
                    row.difficulty = cursor.getLong(songDifficultyColumn);
                    row.modifier = cursor.getLong(modifierColumn);
                    row.health = cursor.getLong(healthColumn);
                    row.ct = cursor.getLong(ctColumn);
                    row.validate();
                    if (rows.put(row.key(), row) != null)
                        throw new StorageException(Reason.DUPLICATE_SCORE);
                }
            }
            HashSet<String> clearKeys = new HashSet<>();
            try (Cursor cursor =
                    db.rawQuery("SELECT " + String.join(",", CLEAR) + " FROM cleartypes", null)) {
                int songIdColumn = cursor.getColumnIndexOrThrow("songId");
                int songDifficultyColumn = cursor.getColumnIndexOrThrow("songDifficulty");
                int clearTypeColumn = cursor.getColumnIndexOrThrow("clearType");
                int ctColumn = cursor.getColumnIndexOrThrow("ct");
                while (cursor.moveToNext()) {
                    for (int i = 0; i < CLEAR.length; i++)
                        if (cursor.isNull(i)) throw new StorageException(Reason.INVALID_CLEAR);
                    String key =
                            cursor.getString(songIdColumn)
                                    + "\u0000"
                                    + cursor.getLong(songDifficultyColumn);
                    Row row = rows.get(key);
                    if (row == null || !clearKeys.add(key))
                        throw new StorageException(Reason.INVALID_CLEAR);
                    row.clearType = cursor.getLong(clearTypeColumn);
                    row.clearCt = cursor.getLong(ctColumn);
                    row.validate();
                }
            }
            if (clearKeys.size() != rows.size()) throw new StorageException(Reason.INVALID_CLEAR);
            return new Data(rows, version);
        } catch (RuntimeException e) {
            Reason reason =
                    e instanceof IllegalArgumentException
                            ? Reason.INVALID_SCORE
                            : Reason.INVALID_SAVE;
            throw new StorageException(reason, e);
        }
    }

    static void portable(File dest, Data data) throws IOException {
        if (dest.exists()) throw new IOException("目标文件已存在");
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(dest, null)) {
            db.execSQL(
                    "CREATE TABLE purchaseentries("
                            + "id integer primary key autoincrement not null, "
                            + "checksum text, sku text, receipt text, "
                            + "receiptCipheredPayload text)");
            db.execSQL(
                    "CREATE TABLE schemaversion(appliedVersion int unique primary key not null)");
            db.execSQL("INSERT INTO schemaversion VALUES (?)", new Object[] {data.schemaVersion});
            db.execSQL(
                    "CREATE TABLE scores(id integer primary key autoincrement not null, "
                            + "version int, score int, shinyPerfectCount int, perfectCount int, "
                            + "nearCount int, missCount int, date int, songId text, "
                            + "songDifficulty int, modifier int, health int, ct int default 0)");
            db.execSQL(
                    "CREATE TABLE cleartypes(id integer primary key autoincrement not null, "
                            + "songId text, songDifficulty int, clearType int, ct int default 0)");
            replaceRows(db, data.rows);
        }
        if (!data.sameScores(read(dest))) throw new IOException("导出验证失败");
    }

    public static final class Origin {
        public final String target, source;
        final String hash;
        public final boolean fullRestore;

        Origin(String target, String hash, String source) {
            this(target, hash, source, false);
        }

        Origin(String target, String hash, String source, boolean fullRestore) {
            this.target = target;
            this.hash = hash;
            this.source = SaveFiles.source(source);
            this.fullRestore = fullRestore;
        }

        boolean game() {
            return target != null && !target.isEmpty() && hash != null && !hash.isEmpty();
        }
    }

    public static boolean canWriteOrigin(Origin origin, String readyGame, String selected) {
        return origin != null
                && selected != null
                && selected.equals(readyGame)
                && (!origin.game() || selected.equals(origin.target));
    }

    static void setOrigin(File file, Origin origin) throws IOException {
        try (SQLiteDatabase db =
                SQLiteDatabase.openDatabase(
                        file.getPath(),
                        null,
                        SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
            if (origin == null) origin = new Origin("", "", SaveFiles.IMPORT);
            db.execSQL(
                    "CREATE TABLE arc_editor_origin(target TEXT NOT NULL, hash TEXT NOT NULL, "
                            + "source TEXT NOT NULL, fullRestore INTEGER NOT NULL)");
            db.execSQL(
                    "INSERT INTO arc_editor_origin VALUES (?,?,?,?)",
                    new Object[] {
                        origin.target, origin.hash, origin.source, origin.fullRestore ? 1 : 0
                    });
        }
    }

    // 独立导入的文件记录空目标和空摘要
    public static Origin origin(File file) throws IOException {
        try (SQLiteDatabase db =
                SQLiteDatabase.openDatabase(
                        file.getPath(),
                        null,
                        SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
            try (Cursor cursor =
                    db.rawQuery(
                            "SELECT count(*) FROM sqlite_master WHERE type='table' AND "
                                    + "name='arc_editor_origin'",
                            null)) {
                if (!cursor.moveToFirst() || cursor.getLong(0) == 0) return null;
            }
            try (Cursor cursor = db.rawQuery("SELECT * FROM arc_editor_origin", null)) {
                if (!cursor.moveToFirst()) throw new StorageException(Reason.INVALID_SAVE);
                // 旧版工作存档没有恢复标记，按原来的增量写回处理。
                int restore = cursor.getColumnIndex("fullRestore");
                Origin origin =
                        new Origin(
                                cursor.getString(cursor.getColumnIndexOrThrow("target")),
                                cursor.getString(cursor.getColumnIndexOrThrow("hash")),
                                cursor.getString(cursor.getColumnIndexOrThrow("source")),
                                restore >= 0 && cursor.getInt(restore) == 1);
                if (cursor.moveToNext()
                        || origin.target.isEmpty() != origin.hash.isEmpty()
                        || origin.game() && !origin.hash.matches("[a-f0-9]{64}"))
                    throw new StorageException(Reason.INVALID_SAVE);
                return origin;
            }
        } catch (RuntimeException e) {
            throw new StorageException(Reason.INVALID_SAVE, e);
        }
    }

    private static long nextId(SQLiteDatabase db) {
        long max = 0;
        for (String table : new String[] {"scores", "cleartypes"}) {
            try (Cursor cursor = db.rawQuery("SELECT COALESCE(MAX(id),0) FROM " + table, null)) {
                if (cursor.moveToFirst()) max = Math.max(max, cursor.getLong(0));
            }
        }
        try (Cursor cursor =
                db.rawQuery(
                        "SELECT count(*) FROM sqlite_master WHERE name='sqlite_sequence'", null)) {
            if (cursor.moveToFirst() && cursor.getLong(0) > 0)
                try (Cursor seq =
                        db.rawQuery(
                                "SELECT COALESCE(MAX(seq),0) FROM sqlite_sequence WHERE name "
                                        + "IN ('scores','cleartypes')",
                                null)) {
                    if (seq.moveToFirst()) max = Math.max(max, seq.getLong(0));
                }
        }
        if (max == Long.MAX_VALUE) throw new IllegalArgumentException("成绩 ID 已达到上限");
        return max + 1;
    }

    private static ContentValues scoreFields(Row row) {
        ContentValues values = new ContentValues();
        values.put("version", row.version);
        values.put("score", row.score);
        values.put("shinyPerfectCount", row.shiny);
        values.put("perfectCount", row.pure);
        values.put("nearCount", row.far);
        values.put("missCount", row.lost);
        values.put("date", row.date);
        values.put("modifier", row.modifier);
        values.put("health", row.health);
        values.put("ct", row.ct);
        return values;
    }

    private static ContentValues clearFields(Row row) {
        ContentValues values = new ContentValues();
        values.put("clearType", row.clearType);
        values.put("ct", row.clearCt);
        return values;
    }

    private static void insertRow(SQLiteDatabase db, Row row, long id) {
        ContentValues score = scoreFields(row);
        ContentValues clear = clearFields(row);
        for (ContentValues values : new ContentValues[] {score, clear}) {
            values.put("id", id);
            values.put("songId", row.song);
            values.put("songDifficulty", row.difficulty);
        }
        db.insertOrThrow("scores", null, score);
        db.insertOrThrow("cleartypes", null, clear);
    }

    private static void updateFields(
            SQLiteDatabase db, String table, ContentValues before, ContentValues after, Row row) {
        ArrayList<String> sets = new ArrayList<>();
        ArrayList<Object> args = new ArrayList<>();
        for (String column : after.keySet()) {
            if (Objects.equals(before.get(column), after.get(column))) continue;
            sets.add(column + "=?");
            args.add(after.get(column));
        }
        if (sets.isEmpty()) return;
        args.add(row.song);
        args.add(row.difficulty);
        db.execSQL(
                "UPDATE "
                        + table
                        + " SET "
                        + String.join(",", sets)
                        + " WHERE songId=? AND songDifficulty=?",
                args.toArray());
    }

    static Data applyDelta(File dest, SaveDelta plan) throws IOException {
        Data original = read(dest);
        plan.verifySource(original);
        if (plan.changes.isEmpty()) return original;
        try (SQLiteDatabase db =
                SQLiteDatabase.openDatabase(
                        dest.getPath(),
                        null,
                        SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
            db.disableWriteAheadLogging();
            try (Cursor cursor = db.rawQuery("PRAGMA journal_mode=DELETE", null)) {
                if (!cursor.moveToFirst() || !"delete".equalsIgnoreCase(cursor.getString(0)))
                    throw new IOException("无法切换到回滚日志模式");
            }
            db.beginTransaction();
            try {
                long next = plan.added > 0 ? nextId(db) : 0;
                for (Difference change : plan.changes) {
                    Row old = change.first, row = change.second;
                    if (row == null) {
                        db.execSQL(
                                "DELETE FROM cleartypes WHERE songId=? AND songDifficulty=?",
                                new Object[] {old.song, old.difficulty});
                        db.execSQL(
                                "DELETE FROM scores WHERE songId=? AND songDifficulty=?",
                                new Object[] {old.song, old.difficulty});
                    } else if (old == null) {
                        row.validate();
                        long id = next++;
                        if (id <= 0) throw new IllegalArgumentException("成绩 ID 已达到上限");
                        insertRow(db, row, id);
                    } else {
                        row.validate();
                        updateFields(db, "scores", scoreFields(old), scoreFields(row), row);
                        updateFields(db, "cleartypes", clearFields(old), clearFields(row), row);
                    }
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        Data check = read(dest);
        if (!plan.result.sameScores(check)) throw new StorageException(Reason.VERIFY_FAILED);
        for (Row row : original.rows.values())
            if (check.rows.containsKey(row.key()) && check.rows.get(row.key()).id != row.id)
                throw new StorageException(Reason.VERIFY_FAILED);
        return check;
    }

    private static void replaceRows(SQLiteDatabase db, Map<String, Row> rows) {
        db.beginTransaction();
        try {
            db.delete("scores", null, null);
            db.delete("cleartypes", null, null);
            HashSet<Long> used = new HashSet<>();
            long next = 1;
            for (Row row : rows.values()) {
                row.validate();
                long id = row.id;
                if (id <= 0 || used.contains(id)) {
                    while (used.contains(next)) next++;
                    id = next++;
                }
                used.add(id);
                insertRow(db, row, id);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
