package moe.wsd.arcsave.catalog;

import moe.wsd.arcsave.games.RootAccess;
import moe.wsd.arcsave.games.RootAccess.Target;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

final class RootCatalog {
    private RootCatalog() {}

    static void readPrivate(Target target, String song, int difficulty, OutputStream out)
            throws Exception {
        List<String> paths = CatalogPaths.relative(song, difficulty);
        long limit = song.isEmpty() ? CatalogPaths.INDEX_LIMIT : CatalogPaths.IMAGE_LIMIT;
        ArrayList<String> roots = new ArrayList<>();
        for (String root :
                new String[] {
                    "/data/user/" + target.user + "/" + target.pkg + "/files",
                    target.user == 0
                            ? "/data/data/" + target.pkg + "/files"
                            : "/data/user/" + target.user + "/" + target.pkg + "/files"
                }) {
            for (String suffix : new String[] {"/cb/active/songs", "/songs", "/assets/songs"})
                roots.add(root + suffix);
        }
        StringBuilder cmd = new StringBuilder(RootAccess.ROOT + "for B in ");
        for (String root : roots) cmd.append("'").append(root).append("' ");
        cmd.append(
                "; do R=$(readlink -f \"$B\") || continue; "
                        + "test -d \"$R\" || continue; case \"$R\" in ");
        for (int i = 0; i < roots.size(); i++) {
            if (i > 0) cmd.append("|");
            cmd.append("'").append(roots.get(i)).append("'");
        }
        cmd.append(") ;; *) continue ;; esac; for P in ");
        for (String path : paths) cmd.append("'").append(path).append("' ");
        cmd.append("; do F=\"$B/$P\"; ")
                .append("test -f \"$F\" && test ! -L \"$F\" && test -r \"$F\" || continue; ")
                .append("test \"$(readlink -f \"$F\")\" = \"$R/$P\" || continue; ")
                .append("N=$(stat -c %s \"$F\") || continue; test \"$N\" -gt 0 && test \"$N\" -le ")
                .append(limit)
                .append(" || continue; head -c ")
                .append(limit + 1)
                .append(" \"$F\"; exit $?; done; done; echo NO_RESOURCE >&2; exit 40");
        RootAccess.read(cmd.toString(), out, limit);
    }

    static void readBundled(Target target, String song, int difficulty, OutputStream out)
            throws Exception {
        List<String> paths = CatalogPaths.apkEntries(song, difficulty);
        long limit = song.isEmpty() ? CatalogPaths.INDEX_LIMIT : CatalogPaths.IMAGE_LIMIT;
        StringBuilder entries = new StringBuilder();
        for (String path : paths) entries.append(RootAccess.shellQuote(path)).append(" ");
        StringBuilder cmd = new StringBuilder(RootAccess.ROOT);
        cmd.append("for A in $(pm path --user ")
                .append(target.user)
                .append(" ")
                .append(RootAccess.shellQuote(target.pkg))
                .append(
                        " | sed -n 's/^package://p'); do "
                                + "test -f \"$A\" && test ! -L \"$A\" || continue; ")
                .append("INDEX=$(unzip -l \"$A\" ")
                .append(entries)
                .append("2>/dev/null | awk '$1 ~ /^[0-9]+$/ && NF==4 {print $1,$4}'); ")
                .append("for E in ")
                .append(entries)
                .append("; do ")
                .append(
                        "N=$(printf '%s\\n' \"$INDEX\" | "
                                + "awk -v entry=\"$E\" '$2==entry{print $1;exit}'); ")
                .append("test -n \"$N\" && test \"$N\" -gt 0 && test \"$N\" -le ")
                .append(limit)
                .append(" || continue; unzip -p \"$A\" \"$E\" 2>/dev/null | head -c ")
                .append(limit + 1)
                .append("; exit 0; done; done; echo NO_RESOURCE >&2; exit 40");
        RootAccess.read(cmd.toString(), out, limit);
    }
}
