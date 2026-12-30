package moe.wsd.arcsave.scores;

import java.util.*;

public final class SaveModel {
    private SaveModel() {}

    private static final String[] DIFFICULTIES = {
        "Past", "Present", "Future", "Beyond", "Eternal"
    };

    public static boolean isChartDifficulty(long difficulty) {
        return difficulty >= 0 && difficulty < DIFFICULTIES.length;
    }

    public enum Policy {
        HIGHER,
        CURRENT,
        IMPORTED
    }

    static final long MAX_SCORE = 10_200_000L,
            MAX_JUDGMENTS = 200_000L,
            MIN_HEALTH = -1L,
            MAX_HEALTH = 100L;

    public static final class Row {
        public long id,
                version,
                score,
                shiny,
                pure,
                far,
                lost,
                date,
                difficulty,
                modifier,
                health,
                ct,
                clearType,
                clearCt;
        public String song;

        public Row copy() {
            Row copy = new Row();
            copy.id = id;
            copy.version = version;
            copy.score = score;
            copy.shiny = shiny;
            copy.pure = pure;
            copy.far = far;
            copy.lost = lost;
            copy.date = date;
            copy.difficulty = difficulty;
            copy.modifier = modifier;
            copy.health = health;
            copy.ct = ct;
            copy.clearType = clearType;
            copy.clearCt = clearCt;
            copy.song = song;
            return copy;
        }

        public String key() {
            return song + "\u0000" + difficulty;
        }

        public String difficultyName() {
            return isChartDifficulty(difficulty)
                    ? DIFFICULTIES[(int) difficulty]
                    : "D" + difficulty;
        }

        public String grade() {
            if (score >= 9_900_000) return "EX+";
            if (score >= 9_800_000) return "EX";
            if (score >= 9_500_000) return "AA";
            if (score >= 9_200_000) return "A";
            if (score >= 8_900_000) return "B";
            if (score >= 8_600_000) return "C";
            return "D";
        }

        public boolean same(Row other) {
            return other != null
                    && version == other.version
                    && score == other.score
                    && shiny == other.shiny
                    && pure == other.pure
                    && far == other.far
                    && lost == other.lost
                    && date == other.date
                    && difficulty == other.difficulty
                    && modifier == other.modifier
                    && health == other.health
                    && ct == other.ct
                    && clearType == other.clearType
                    && clearCt == other.clearCt
                    && song.equals(other.song);
        }

        public void validate() {
            // 保留存档中的未知编号，新增谱面另按 songlist 校验
            if (song == null
                    || song.isEmpty()
                    || song.length() > 256
                    || song.indexOf('\0') >= 0
                    || difficulty < 0
                    || difficulty > 20) throw new IllegalArgumentException("曲目 ID 或难度不合法");
            if (version < 0
                    || score < 0
                    || score > MAX_SCORE
                    || pure < 0
                    || far < 0
                    || lost < 0
                    || shiny < 0
                    || shiny > pure
                    || pure > MAX_JUDGMENTS
                    || far > MAX_JUDGMENTS
                    || lost > MAX_JUDGMENTS
                    || date < 0
                    || health < MIN_HEALTH
                    || health > MAX_HEALTH
                    || clearType < 0
                    || clearType > 99) throw new IllegalArgumentException("成绩记录字段越界: " + song);
        }
    }

    // 不同版本的时间戳单位不同
    static Long recordedTimeMillis(long value) {
        if (value <= 0) return null;
        long millis = value < 100000000000L ? value * 1000 : value;
        return millis <= 253402300799999L ? millis : null;
    }

    static long calculate(long pure, long far, long lost, long shiny) {
        if (pure < 0
                || far < 0
                || lost < 0
                || shiny < 0
                || shiny > pure
                || pure > MAX_JUDGMENTS
                || far > MAX_JUDGMENTS
                || lost > MAX_JUDGMENTS) throw new IllegalArgumentException("判定数量不合法");
        long notes = pure + far + lost;
        return notes == 0 ? 0 : ((10000000L * pure + 5000000L * far) / notes) + shiny;
    }

    static boolean preferIncoming(Row current, Row incoming) {
        if (incoming.score != current.score) return incoming.score > current.score;
        Long currentTime = recordedTimeMillis(current.date);
        Long incomingTime = recordedTimeMillis(incoming.date);
        return incomingTime != null && (currentTime == null || incomingTime > currentTime);
    }

    public static boolean useIncoming(Row current, Row incoming, Policy policy, Boolean choice) {
        if (choice != null) return choice;
        return policy == Policy.IMPORTED
                || (policy == Policy.HIGHER && preferIncoming(current, incoming));
    }

    public static List<Difference> conflicts(Map<String, Row> first, Map<String, Row> second) {
        List<Difference> result = new ArrayList<>();
        for (Map.Entry<String, Row> entry : first.entrySet()) {
            Row other = second.get(entry.getKey());
            if (other != null && !entry.getValue().same(other))
                result.add(new Difference(entry.getValue(), other));
        }
        return result;
    }

    public static final class Difference {
        public final Row first, second;

        public Difference(Row first, Row second) {
            this.first = first;
            this.second = second;
        }

        public Row representative() {
            return first != null ? first : second;
        }
    }

    public static List<Difference> differences(Map<String, Row> first, Map<String, Row> second) {
        Set<String> keys = new TreeSet<>(first.keySet());
        keys.addAll(second.keySet());
        List<Difference> result = new ArrayList<>();
        for (String key : keys) {
            Row firstRow = first.get(key), secondRow = second.get(key);
            if (firstRow == null || secondRow == null || !firstRow.same(secondRow))
                result.add(new Difference(firstRow, secondRow));
        }
        return result;
    }

    // 新成绩以数值输入为准，单独修改通关类型不计入编辑
    static final class ScoreInput {
        enum Issue {
            NONE,
            NUMBER,
            SHINY,
            NOTES,
            SCORE
        }

        enum Field {
            SCORE(MAX_SCORE),
            PURE(MAX_JUDGMENTS),
            SHINY(MAX_JUDGMENTS),
            FAR(MAX_JUDGMENTS),
            LOST(MAX_JUDGMENTS),
            HEALTH(MAX_HEALTH);

            final long limit;

            Field(long limit) {
                this.limit = limit;
            }
        }

        final Field invalidField;
        final long score, calculated;
        private final long pure, shiny, far, lost, health;
        final Issue issue;

        ScoreInput(
                boolean isNew,
                String score,
                String pure,
                String shiny,
                String far,
                String lost,
                String health) {
            Parser parser = new Parser(isNew);
            this.score = parser.read(Field.SCORE, score);
            this.pure = parser.read(Field.PURE, pure);
            this.shiny = parser.read(Field.SHINY, shiny);
            this.far = parser.read(Field.FAR, far);
            this.lost = parser.read(Field.LOST, lost);
            this.health = parser.read(Field.HEALTH, health);
            invalidField = parser.invalidField;
            boolean excessive = this.shiny > this.pure;
            boolean noNotes = isNew && this.pure + this.far + this.lost == 0;
            calculated =
                    parser.judgmentsValid && !excessive && !noNotes
                            ? calculate(this.pure, this.far, this.lost, this.shiny)
                            : -1;
            if (invalidField != null) issue = Issue.NUMBER;
            else if (excessive) issue = Issue.SHINY;
            else if (noNotes) issue = Issue.NOTES;
            else issue = this.score != calculated ? Issue.SCORE : Issue.NONE;
        }

        private static final class Parser {
            final boolean isNew;
            Field invalidField;
            boolean judgmentsValid = true;

            Parser(boolean isNew) {
                this.isNew = isNew;
            }

            long read(Field field, String raw) {
                if (raw.isEmpty()) return isNew ? 0 : invalid(field);
                if (field == Field.HEALTH && raw.equals("-1")) return MIN_HEALTH;
                long value = 0;
                for (int i = 0; i < raw.length(); i++) {
                    int digit = raw.charAt(i) - '0';
                    if (digit < 0 || digit > 9) return invalid(field);
                    value = value * 10 + digit;
                    if (value > field.limit) return invalid(field);
                }
                return value;
            }

            private long invalid(Field field) {
                if (invalidField == null) invalidField = field;
                if (field != Field.SCORE && field != Field.HEALTH) judgmentsValid = false;
                return 0;
            }
        }

        void applyTo(Row row) {
            if (issue != Issue.NONE) throw new IllegalStateException();
            row.score = score;
            row.pure = pure;
            row.shiny = shiny;
            row.far = far;
            row.lost = lost;
            row.health = health;
        }
    }

    static boolean hasNumericInput(String... fields) {
        for (String field : fields) {
            for (int i = 0; i < field.length(); i++) {
                if (Character.isDigit(field.charAt(i))) return true;
            }
        }
        return false;
    }

    static Row newChart(Map<String, Row> existing, String song, long difficulty, long nowMillis) {
        if (!isChartDifficulty(difficulty)) throw new IllegalArgumentException("难度不合法");
        Row row = new Row();
        row.song = song;
        row.difficulty = difficulty;
        row.id = 0;
        Map<Long, Integer> versions = new LinkedHashMap<>();
        Row sameSong = null;
        long latest = 0;
        for (Row old : existing.values()) {
            versions.put(old.version, versions.getOrDefault(old.version, 0) + 1);
            if (old.song.equals(song)) sameSong = old;
            latest = Math.max(latest, old.date);
        }
        row.version =
                sameSong != null
                        ? sameSong.version
                        : versions.entrySet().stream()
                                .max(Map.Entry.comparingByValue())
                                .map(Map.Entry::getKey)
                                .orElse(1L);
        row.date = latest >= 100000000000L ? nowMillis : nowMillis / 1000L;
        row.health = 0;
        row.clearType = 0;
        row.ct = 0;
        row.clearCt = 0;
        row.validate();
        return row;
    }

    public static final class MergeResult {
        public final LinkedHashMap<String, Row> rows;
        public int conflicts;

        MergeResult(LinkedHashMap<String, Row> rows) {
            this.rows = rows;
        }
    }

    public static MergeResult merge(
            Map<String, Row> current,
            Map<String, Row> incoming,
            Policy mode,
            Map<String, Boolean> override) {
        LinkedHashMap<String, Row> out = new LinkedHashMap<>();
        for (Row row : current.values()) out.put(row.key(), row.copy());
        MergeResult result = new MergeResult(out);
        for (Row in : incoming.values()) {
            Row was = out.get(in.key());
            if (was == null) {
                out.put(in.key(), in.copy());
                continue;
            }
            if (was.same(in)) continue;
            result.conflicts++;
            Boolean choice = override == null ? null : override.get(in.key());
            if (useIncoming(was, in, mode, choice)) out.put(in.key(), in.copy());
        }
        return result;
    }
}
