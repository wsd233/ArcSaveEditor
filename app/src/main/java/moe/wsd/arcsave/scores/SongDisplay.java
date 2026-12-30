package moe.wsd.arcsave.scores;

import java.util.*;
import moe.wsd.arcsave.scores.SaveModel.Row;

// 特殊处理Last Eternity
public final class SongDisplay {
    private static final String LAST = "last";
    private static final String ETERNITY = "lasteternity";

    private SongDisplay() {}

    public static String groupId(String song) {
        return ETERNITY.equals(song) ? LAST : song;
    }

    public static String groupTitle(String id, String title, String fallback) {
        if (title != null) return title;
        return LAST.equals(id) ? "Last" : fallback;
    }

    public static String variant(Row row) {
        if (row.difficulty != 3) return null;
        if (LAST.equals(row.song)) return "Moment";
        if (ETERNITY.equals(row.song)) return "Eternity";
        return null;
    }

    public static final Comparator<Row> ORDER =
            Comparator.comparingLong((Row row) -> row.difficulty).thenComparing(row -> row.song);

    static List<Row> charts(
            String group,
            List<Row> played,
            Map<String, ? extends Set<Long>> catalog,
            List<Row> drafts) {
        Map<String, Row> rows = new LinkedHashMap<>();
        for (Row row : played) rows.put(row.key(), row);
        for (Row row : drafts) rows.putIfAbsent(row.key(), row);
        addUnplayed(rows, group, catalog.get(group));
        if (LAST.equals(group)) addUnplayed(rows, ETERNITY, catalog.get(ETERNITY));
        List<Row> result = new ArrayList<>(rows.values());
        result.sort(ORDER);
        return result;
    }

    private static void addUnplayed(Map<String, Row> rows, String song, Set<Long> difficulties) {
        if (difficulties == null) return;
        for (long difficulty : difficulties) {
            Row row = new Row();
            row.song = song;
            row.difficulty = difficulty;
            rows.putIfAbsent(row.key(), row);
        }
    }
}
