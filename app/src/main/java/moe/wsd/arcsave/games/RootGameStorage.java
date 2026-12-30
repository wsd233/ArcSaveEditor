package moe.wsd.arcsave.games;

import moe.wsd.arcsave.games.RootAccess.Target;
import moe.wsd.arcsave.io.FileIO;
import moe.wsd.arcsave.save.SaveDb;
import moe.wsd.arcsave.save.WriteSession;

import java.io.*;

public final class RootGameStorage {
    private final String live;
    private final Target target;
    private final String quiet;

    RootGameStorage(Target target) throws Exception {
        this.target = target;
        String primary = target.path(), alternate = target.alternatePath();
        String check =
                RootAccess.ROOT
                        + "for L in '"
                        + alternate
                        + "' '"
                        + primary
                        + "'; do R=$(readlink -f \"$L\" 2>/dev/null) || continue; "
                        + "if { test \"$R\" = '"
                        + primary
                        + "' || test \"$R\" = '"
                        + alternate
                        + "'; } && test -f \"$L\" && test ! -L \"$L\" && test -r \"$L\"; "
                        + "then printf '%s\\n' \"$L\"; exit 0; fi; done; "
                        + "echo NO_SAVE >&2; exit 33";
        String result = RootAccess.runText(check).trim();
        if (!result.equals(primary) && !result.equals(alternate))
            throw new IOException("Root 返回了未预期的存档路径");
        live = result;
        quiet = processCheck(target);
    }

    static String processCheck(Target target) {
        String pattern = target.pkg.replace(".", "\\.");
        return String.format(
                java.util.Locale.ROOT,
                """
                unknown_game_state() { echo GAME_STATE_UNKNOWN >&2; exit 42; }
                PROCS=$(ps -A -o PID,NAME) || unknown_game_state
                PIDS=$(printf '%%s\\n' "$PROCS" | awk '
                    NR == 1 { if ($1 != "PID" || $2 != "NAME") exit 1; next }
                    NF < 2 || $1 !~ /^[0-9]+$/ { exit 1 }
                    $2 ~ /^%s(:|$)/ { print $1 }
                    END { if (NR < 2) exit 1 }
                ') || unknown_game_state
                for P in $PIDS; do
                    N=$(awk '/^Uid:/ {print $2; exit}' "/proc/$P/status" 2>/dev/null) ||
                        unknown_game_state
                    case "$N" in ''|*[!0-9]*) unknown_game_state ;; esac
                    if test $((N / 100000)) -eq %d; then echo GAME_RUNNING >&2; exit 32; fi
                done
                """,
                pattern,
                target.user);
    }

    static String diagnose(Target target) throws Exception {
        return RootAccess.runText(diagnosticCommand(target));
    }

    static String diagnosticCommand(Target target) {
        String primary = target.path(), alternate = target.alternatePath();
        String locations =
                "'" + primary + "'" + (primary.equals(alternate) ? "" : " '" + alternate + "'");
        return "printf 'UID: '; id -u; "
                + "printf 'SELinux: %s\n' \"$(id -Z 2>/dev/null)\"; "
                + "printf 'Mount namespace: '; readlink /proc/self/ns/mnt; "
                + "printf 'Init mount namespace: '; readlink /proc/1/ns/mnt; "
                + "PREV=''; for L in "
                + locations
                + "; do IDENT=$(stat -L -c '%d:%i' \"$L\" 2>/dev/null || true); "
                + "if test -n \"$IDENT\" && test \"$IDENT\" = \"$PREV\"; then continue; fi; "
                + "test -n \"$IDENT\" && PREV=\"$IDENT\"; printf '\\nPath: %s\\n' \"$L\"; "
                + "test -d \"$(dirname \"$L\")\" && echo 'directory: visible' "
                + "|| echo 'directory: hidden'; "
                + "test -f \"$L\" && echo 'file: exists' || echo 'file: missing or inaccessible'; "
                + "test -r \"$L\" && echo 'read: allowed' || echo 'read: denied'; "
                + "if test -r \"$L\" && head -c 16 \"$L\" 2>/dev/null "
                + "| grep -aq 'SQLite format 3'; then echo 'SQLite header: OK'; "
                + "else echo 'SQLite header: unavailable or invalid'; "
                + "fi; done; exit 0";
    }

    private String containmentCheck() {
        String primary = target.path(), alt = target.alternatePath();
        return "R=$(readlink -f \"$L\") || { echo NO_SAVE >&2; exit 33; }; { test \"$R\" = '"
                + primary
                + "' || test \"$R\" = '"
                + alt
                + "'; } && test ! -L \"$L\" || { echo NO_SAVE >&2; exit 33; }; ";
    }

    private String prefix() {
        return "set -e; "
                + RootAccess.ROOT
                + "L='"
                + live
                + "'; "
                + quiet
                + containmentCheck()
                + "test -f \"$L\" && test ! -L \"$L\" && test -r \"$L\" "
                + "|| { echo NO_SAVE >&2; exit 33; }; "
                + "for s in -wal -journal; do test ! -s \"$L$s\" "
                + "|| { echo LIVE_JOURNAL >&2; exit 34; }; done; ";
    }

    public void snapshot(File out) throws Exception {
        String command =
                prefix()
                        + "H=$(sha256sum \"$L\" | cut -d ' ' -f1); cat \"$L\"; "
                        + quiet
                        + "test \"$H\" = \"$(sha256sum \"$L\" | cut -d ' ' -f1)\" "
                        + "|| { echo STALE >&2; exit 35; }";
        try (OutputStream stream = new FileOutputStream(out)) {
            RootAccess.read(command, stream, SaveDb.MAX_FILE);
        }
        SaveDb.checkFile(out);
    }

    public String commit(WriteSession session, WriteSession.Context context, File staged)
            throws Exception {
        String oldHash = context.originalHash, newHash = FileIO.sha256(staged);
        long length = staged.length();
        if (!oldHash.matches("[a-f0-9]{64}") || length <= 0 || length > SaveDb.MAX_FILE)
            throw new IOException("文件校验值无效");
        // 子进程准备好副本后等待单次提交许可
        String cmd =
                prefix()
                        + "test \"$(sha256sum \"$L\" | cut -d ' ' -f1)\" = '"
                        + oldHash
                        + "' || { echo STALE >&2; exit 35; }; "
                        + "T=$(mktemp \"$(dirname \"$L\")/.arc-save-XXXXXX\"); "
                        + "trap 'rm -f \"$T\"' EXIT HUP INT TERM; umask 077; "
                        + "head -c "
                        + length
                        + " > \"$T\"; test \"$(sha256sum \"$T\" | cut -d ' ' -f1)\" = '"
                        + newHash
                        + "' || exit 36; "
                        + "O=$(stat -c %u:%g \"$L\"); M=$(stat -c %a \"$L\"); "
                        + "C=$(ls -Zd \"$L\" | awk '{print $1}'); "
                        + "case \"$C\" in u:object_r:*) ;; *) echo CONTEXT >&2; exit 37;; esac; "
                        + "chown \"$O\" \"$T\"; chmod \"$M\" \"$T\"; "
                        + "chcon \"$C\" \"$T\" || { echo CONTEXT >&2; exit 37; }; "
                        + "test \"$(ls -Zd \"$T\" | awk '{print $1}')\" = \"$C\" "
                        + "|| { echo CONTEXT >&2; exit 37; }; "
                        + "test \"$(stat -c %u:%g:%a \"$T\")\" = \"$O:$M\" || exit 38; "
                        + "echo ARC_READY; IFS= read -r permit || exit 35; "
                        + "test \"$permit\" = COMMIT || exit 35; "
                        + quiet
                        + containmentCheck()
                        + "for s in -wal -journal; do test ! -s \"$L$s\" "
                        + "|| { echo LIVE_JOURNAL >&2; exit 34; }; done; "
                        + "test \"$(sha256sum \"$L\" | cut -d ' ' -f1)\" = '"
                        + oldHash
                        + "' || { echo STALE >&2; exit 35; }; "
                        + "mv -f \"$T\" \"$L\"; trap - EXIT HUP INT TERM; echo ARC_REPLACED; sync; "
                        + "test \"$(sha256sum \"$L\" | cut -d ' ' -f1)\" = '"
                        + newHash
                        + "' || exit 39";
        Process process = RootAccess.start(cmd);
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        Thread stderr = RootAccess.capture(process.getErrorStream(), errors);
        try {
            try (OutputStream output = process.getOutputStream();
                    InputStream input = new FileInputStream(staged);
                    BufferedReader reply =
                            new BufferedReader(
                                    new InputStreamReader(process.getInputStream(), "UTF-8"))) {
                FileIO.copy(input, output, SaveDb.MAX_FILE);
                output.flush();
                if (!"ARC_READY".equals(reply.readLine())) {
                    RootAccess.complete(process, stderr, errors);
                    throw new IOException("写入准备失败");
                }
                confirmReplacement(session, context, output, reply);
            }
            RootAccess.complete(process, stderr, errors);
            return newHash;
        } catch (EOFException failure) {
            RootAccess.complete(process, stderr, errors);
            throw new IOException("写入确认失败", failure);
        } finally {
            process.destroy();
        }
    }

    static void confirmReplacement(
            WriteSession session,
            WriteSession.Context context,
            OutputStream command,
            BufferedReader reply)
            throws IOException {
        session.beginCommit(context);
        command.write("COMMIT\n".getBytes("US-ASCII"));
        command.flush();
        if (!"ARC_REPLACED".equals(reply.readLine())) throw new EOFException();
        context.markReplaced();
    }
}
