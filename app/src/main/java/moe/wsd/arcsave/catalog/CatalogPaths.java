package moe.wsd.arcsave.catalog;

import moe.wsd.arcsave.scores.SaveModel;

import java.util.ArrayList;
import java.util.List;

final class CatalogPaths {
    static final long INDEX_LIMIT = 8L * 1024 * 1024, IMAGE_LIMIT = 2L * 1024 * 1024;

    static List<String> apkEntries(String song, int difficulty) {
        List<String> entries = new ArrayList<>();
        String[] prefixes =
                song.isEmpty()
                        ? new String[] {
                            "assets/songs/", "assets/app-data/songs/", "assets/app-data/", "assets/"
                        }
                        : new String[] {"assets/songs/", "assets/app-data/songs/", "assets/"};
        for (String prefix : prefixes)
            for (String relative : relative(song, difficulty)) entries.add(prefix + relative);
        return entries;
    }

    static List<String> relative(String song, int difficulty) {
        List<String> out = new ArrayList<>();
        if (song == null) throw new IllegalArgumentException("Missing song ID");
        if (song.isEmpty()) {
            if (difficulty != -1) throw new IllegalArgumentException("Invalid songlist index");
            out.add("songlist");
            out.add("songlist.json");
            return out;
        }
        if (!CatalogPolicy.validSongId(song) || !SaveModel.isChartDifficulty(difficulty))
            throw new IllegalArgumentException("Invalid jacket request");
        // 下载曲包的曲绘目录带 dl_ 前缀
        String plain = song.startsWith("dl_") ? song.substring(3) : song;
        if (plain.isEmpty()) throw new IllegalArgumentException("Empty song ID");
        for (String dir : new String[] {plain, "dl_" + plain}) {
            for (String name :
                    new String[] {
                        "1080_" + difficulty + "_256.jpg",
                        difficulty + "_256.jpg",
                        "1080_" + difficulty + ".jpg",
                        difficulty + ".jpg",
                        "1080_base_256.jpg",
                        "base_256.jpg",
                        "1080_base.jpg",
                        "base.jpg",
                        "1080_base_256.png",
                        "base_256.png",
                        "1080_base.png",
                        "base.png",
                        "1080_base_256.webp",
                        "base.webp"
                    }) out.add(dir + "/" + name);
        }
        return out;
    }
}
