package moe.wsd.arcsave.save;

import static moe.wsd.arcsave.scores.SaveModel.differences;

import moe.wsd.arcsave.io.StorageException;
import moe.wsd.arcsave.io.StorageException.Reason;
import moe.wsd.arcsave.save.SaveDb.Data;
import moe.wsd.arcsave.scores.SaveModel.Difference;
import moe.wsd.arcsave.scores.SaveModel.Row;

import java.io.IOException;
import java.util.*;

final class SaveDelta {
    final List<Difference> changes = new ArrayList<>();
    final Data result;
    int added, updated, deleted;

    private SaveDelta(Data current) {
        result = new Data(new LinkedHashMap<>(current.rows), current.schemaVersion);
    }

    List<Row> missingCharts(Map<String, ? extends Set<Long>> charts) {
        List<Row> missing = new ArrayList<>();
        for (Difference diff : changes) {
            if (diff.first != null || diff.second == null) continue;
            Row row = diff.second;
            Set<Long> levels = charts.get(row.song);
            if (levels == null || !levels.contains(row.difficulty)) missing.add(row);
        }
        return missing;
    }

    void verifySource(Data original) throws IOException {
        for (Difference change : changes)
            if (!equal(original.rows.get(change.representative().key()), change.first))
                throw new StorageException(Reason.VERIFY_FAILED);
    }

    private static boolean equal(Row first, Row second) {
        return first == null ? second == null : first.same(second);
    }

    static SaveDelta plan(Data baseline, Data desired, Data current) throws IOException {
        if (current.schemaVersion != desired.schemaVersion
                || baseline != null && baseline.schemaVersion != current.schemaVersion)
            throw new StorageException(Reason.SCHEMA_MISMATCH);
        SaveDelta plan = new SaveDelta(current);
        Collection<Difference> wanted;
        if (baseline != null) wanted = differences(baseline.rows, desired.rows);
        else {
            List<Difference> imported = new ArrayList<>();
            for (Row row : desired.rows.values())
                imported.add(new Difference(current.rows.get(row.key()), row));
            wanted = imported;
        }
        for (Difference diff : wanted) {
            String key = diff.representative().key();
            Row now = current.rows.get(key), after = diff.second;
            if (equal(now, after)) continue;
            if (baseline != null && !equal(now, diff.first))
                throw new StorageException(
                        Reason.SCORE_CHANGED,
                        diff.representative().song,
                        diff.representative().difficultyName());
            plan.changes.add(new Difference(now, after));
            if (after == null) {
                plan.deleted++;
                plan.result.rows.remove(key);
            } else {
                if (now == null) plan.added++;
                else plan.updated++;
                Row next = after.copy();
                if (now != null) next.id = now.id;
                plan.result.rows.put(key, next);
            }
        }
        return plan;
    }
}
