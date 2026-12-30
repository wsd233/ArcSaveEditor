package moe.wsd.arcsave.catalog;

import moe.wsd.arcsave.scores.SaveModel;

import java.util.Set;
import java.util.regex.Pattern;

public final class CatalogPolicy {
    private CatalogPolicy() {}

    private static final Pattern SONG_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");

    static boolean validSongId(String id) {
        return id != null && SONG_ID.matcher(id).matches();
    }

    enum Match {
        OFFICIAL,
        CUSTOM,
        UNKNOWN
    }

    public enum Source {
        LOCAL,
        ONLINE,
        ID_ONLY
    }

    public static Source source(boolean rooted, boolean selected, boolean pending) {
        if (pending) return Source.ID_ONLY;
        if (!rooted) return Source.ONLINE;
        return selected ? Source.LOCAL : Source.ID_ONLY;
    }

    static boolean shouldIndexChart(int ratingClass, String hiddenUntil) {
        return SaveModel.isChartDifficulty(ratingClass) && !"always".equals(hiddenUntil);
    }

    static boolean canOfferChart(boolean deleted, int ratingClass, int rating) {
        return !deleted && SaveModel.isChartDifficulty(ratingClass) && rating >= 0;
    }

    static String artworkPath(String id, int difficulty, boolean override, boolean detail) {
        if (!validSongId(id) || !SaveModel.isChartDifficulty(difficulty)) return null;
        return id
                + "/"
                + (override ? Integer.toString(difficulty) : "base")
                + (detail ? "_512.jpg" : "_256.jpg");
    }

    static Match classify(Set<String> songs, Set<String> known, boolean complete) {
        if (songs.isEmpty() || known.isEmpty()) return Match.UNKNOWN;
        if (known.containsAll(songs)) return Match.OFFICIAL;
        return complete ? Match.CUSTOM : Match.UNKNOWN;
    }
}
