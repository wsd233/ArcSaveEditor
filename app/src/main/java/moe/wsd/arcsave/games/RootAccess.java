package moe.wsd.arcsave.games;

import moe.wsd.arcsave.io.FileIO;
import moe.wsd.arcsave.io.StorageException;
import moe.wsd.arcsave.io.StorageException.Reason;

import java.io.*;
import java.util.concurrent.TimeUnit;

public final class RootAccess {
    private RootAccess() {}

    public static final class Target {
        public final String pkg;
        public final int user;

        public Target(String packageName, int userId) {
            if (!GamePackage.isValid(packageName) || userId < 0 || userId > 99999)
                throw new IllegalArgumentException("不合法的应用包名或用户编号");
            pkg = packageName;
            user = userId;
        }

        String path() {
            return "/data/user/" + user + "/" + pkg + "/files/st3";
        }

        String alternatePath() {
            return user == 0 ? "/data/data/" + pkg + "/files/st3" : path();
        }

        public String key() {
            return user + ":" + pkg;
        }

        public String toString() {
            return pkg + " (用户 " + user + ")";
        }
    }

    public static final Target DEFAULT = new Target(GamePackage.DEFAULT, 0);
    public static final String ROOT =
            "test \"$(id -u)\" = 0 || { echo ROOT_DENIED >&2; exit 30; }; ";

    public static final class Denied extends StorageException {
        private static final long serialVersionUID = 1L;

        Denied(Reason reason) {
            super(reason);
        }

        Denied(IOException cause) {
            super(Reason.ROOT_DENIED, cause);
        }
    }

    public static boolean hasVerifiedRoot(int verifiedUid) {
        return verifiedUid == 0;
    }

    public static boolean canUseGames(int uid, boolean pending) {
        return hasVerifiedRoot(uid) && !pending;
    }

    static void requestRoot() throws Exception {
        String uid = runText("id -u").trim();
        if (!"0".equals(uid)) throw new Denied(Reason.ROOT_DENIED);
    }

    private static volatile String rootMode;

    public static String shellQuote(String value) {
        return "'" + value.replace("'", "'\"'\"'") + "'";
    }

    private static String suHelp() {
        Process process = null;
        try {
            process = new ProcessBuilder("su", "--help").redirectErrorStream(true).start();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thread reader = capture(process.getInputStream(), out);
            process.getOutputStream().close();
            if (process.waitFor(3, TimeUnit.SECONDS)) {
                reader.join(500);
                return out.toString("UTF-8");
            }
        } catch (Exception ignored) {
        } finally {
            if (process != null) process.destroyForcibly();
        }
        return "";
    }

    private static ProcessBuilder rootProcess(String mode, String command) {
        return mode.isEmpty()
                ? new ProcessBuilder("su", "-c", command)
                : new ProcessBuilder("su", mode, "-c", command);
    }

    // 选择当前 Root 管理器支持的挂载参数
    private static synchronized String selectRootMode() throws IOException {
        if (rootMode != null) return rootMode;
        String help = suHelp();
        java.util.LinkedHashSet<String> order = new java.util.LinkedHashSet<>();
        if (help.contains("--mount-master")) order.add("--mount-master");
        if (help.contains("-mm")) order.add("-mm");
        if (help.contains("-M")) order.add("-M");
        order.add("");
        order.add("--mount-master");
        order.add("-M");
        order.add("-mm");
        String last = "";
        for (String mode : order) {
            Process process = null;
            try {
                process =
                        rootProcess(mode, globalCommand("printf '%s\\n' ARC_GLOBAL_READY"))
                                .start();
                ByteArrayOutputStream out = new ByteArrayOutputStream(),
                        err = new ByteArrayOutputStream();
                Thread stdout = capture(process.getInputStream(), out),
                        stderr = capture(process.getErrorStream(), err);
                process.getOutputStream().close();
                if (!process.waitFor(25, TimeUnit.SECONDS)) throw new Denied(Reason.ROOT_TIMEOUT);
                stdout.join(500);
                stderr.join(500);
                String output = out.toString("UTF-8"), errors = err.toString("UTF-8");
                if (process.exitValue() == 0 && output.trim().equals("ARC_GLOBAL_READY")) {
                    rootMode = mode;
                    return mode;
                }
                last = (output + " " + errors).trim().toLowerCase(java.util.Locale.ROOT);
                if (last.contains("root_denied")
                        || (!last.contains("nsenter")
                                && !last.contains("mount_namespace")
                                && (last.contains("permission denied")
                                        || last.contains("access denied")
                                        || last.contains("not allowed")
                                        || last.contains("request rejected"))))
                    throw new Denied(Reason.ROOT_DENIED);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Root 权限检查中断", e);
            } finally {
                if (process != null) process.destroyForcibly();
            }
        }
        throw new Denied(Reason.ROOT_NAMESPACE);
    }

    private static String globalCommand(String cmd) {
        String guarded =
                ROOT
                        + "S=$(readlink /proc/self/ns/mnt); G=$(readlink /proc/1/ns/mnt); "
                        + "test -n \"$S\" && test \"$S\" = \"$G\" "
                        + "|| { echo MOUNT_NAMESPACE >&2; exit 41; }; "
                        + cmd;
        String quoted = shellQuote(guarded);
        // 仅当前子进程进入系统挂载命名空间
        return ROOT
                + "S=$(readlink /proc/self/ns/mnt); G=$(readlink /proc/1/ns/mnt); "
                + "if test -n \"$S\" && test \"$S\" = \"$G\"; then exec /system/bin/sh -c "
                + quoted
                + "; fi; "
                + "command -v nsenter >/dev/null 2>&1 || { echo MOUNT_NAMESPACE >&2; exit 41; }; "
                + "exec nsenter -t 1 -m -- /system/bin/sh -c "
                + quoted;
    }

    static Process start(String cmd) throws IOException {
        String global = globalCommand(cmd);
        final Process process;
        try {
            process = rootProcess(selectRootMode(), global).start();
        } catch (IOException e) {
            if (e instanceof Denied) throw e;
            throw new Denied(e);
        }
        Thread watchdog =
                new Thread(
                        () -> {
                            try {
                                if (!process.waitFor(45, TimeUnit.SECONDS))
                                    process.destroyForcibly();
                            } catch (InterruptedException ignored) {
                            }
                        });
        watchdog.setDaemon(true);
        watchdog.start();
        return process;
    }

    static Thread capture(InputStream in, ByteArrayOutputStream dst) {
        return capture(in, dst, 8192);
    }

    private static Thread capture(InputStream in, ByteArrayOutputStream dst, int limit) {
        Thread reader =
                new Thread(
                        () -> {
                            try (InputStream input = in) {
                                byte[] buffer = new byte[1024];
                                int count;
                                while ((count = input.read(buffer)) != -1) {
                                    if (dst.size() < limit)
                                        dst.write(buffer, 0, Math.min(count, limit - dst.size()));
                                }
                            } catch (IOException ignored) {
                            }
                        });
        reader.setDaemon(true);
        reader.start();
        return reader;
    }

    static String runText(String cmd) throws Exception {
        return runText(cmd, 8192);
    }

    static String runText(String cmd, int limit) throws Exception {
        Process process = start(cmd);
        ByteArrayOutputStream errors = new ByteArrayOutputStream(),
                output = new ByteArrayOutputStream();
        Thread stderr = capture(process.getErrorStream(), errors),
                stdout = capture(process.getInputStream(), output, limit);
        try {
            process.getOutputStream().close();
            complete(process, stderr, errors);
            stdout.join(1500);
            if (stdout.isAlive() || output.size() >= limit) throw new IOException("命令输出过大");
            return output.toString("UTF-8");
        } finally {
            process.destroy();
        }
    }

    static void complete(Process process, Thread stderr, ByteArrayOutputStream errors)
            throws Exception {
        if (!process.waitFor(25, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new StorageException(Reason.ROOT_TIMEOUT);
        }
        stderr.join(1000);
        if (process.exitValue() != 0) {
            String message = errors.toString("UTF-8");
            if (message.contains("GAME_RUNNING")) throw new StorageException(Reason.GAME_RUNNING);
            if (message.contains("GAME_STATE_UNKNOWN") || process.exitValue() == 42)
                throw new StorageException(Reason.GAME_STATE_UNKNOWN);
            if (message.contains("LIVE_JOURNAL"))
                throw new StorageException(Reason.PENDING_JOURNAL);
            if (message.contains("STALE")) throw new StorageException(Reason.SAVE_CHANGED);
            if (message.contains("ROOT_DENIED")
                    || message.trim()
                            .matches(
                                    "(?i)(?:su: *)?(?:permission denied|access denied|"
                                            + "not allowed|request rejected)[.!]?"))
                throw new Denied(Reason.ROOT_DENIED);
            if (message.contains("MOUNT_NAMESPACE") || process.exitValue() == 41)
                throw new Denied(Reason.ROOT_NAMESPACE);
            if (message.contains("NO_SAVE")) throw new StorageException(Reason.SAVE_INACCESSIBLE);
            if (message.contains("CONTEXT")) throw new StorageException(Reason.INVALID_CONTEXT);
            throw new StorageException(Reason.ROOT_FAILED, process.exitValue());
        }
    }

    public static void read(String command, OutputStream out, long limit) throws Exception {
        Process process = start(command);
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        Thread stderr = capture(process.getErrorStream(), errors);
        try {
            process.getOutputStream().close();
            try (InputStream input = process.getInputStream()) {
                FileIO.copy(input, out, limit);
                out.flush();
            }
            complete(process, stderr, errors);
        } finally {
            process.destroy();
        }
    }
}
