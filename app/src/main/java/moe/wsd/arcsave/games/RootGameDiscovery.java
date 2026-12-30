package moe.wsd.arcsave.games;

import moe.wsd.arcsave.games.RootAccess.Target;

import java.util.*;

final class RootGameDiscovery {
    private RootGameDiscovery() {}

    static final class InstalledTarget {
        final Target target;
        final String apkPath;

        InstalledTarget(Target target, String apkPath) {
            this.target = target;
            this.apkPath = apkPath;
        }
    }

    static List<InstalledTarget> listLaunchers(int uid, boolean pending) throws Exception {
        if (!RootAccess.canUseGames(uid, pending)) return Collections.emptyList();
        String cmd =
                RootAccess.ROOT
                        + "for U in $(pm list users | "
                        + "sed -n 's/.*UserInfo{\\([0-9][0-9]*\\):.*/\\1/p'); do "
                        + "case \"$U\" in ''|*[!0-9]*) continue ;; esac; "
                        + "cmd package query-activities --brief --components --user \"$U\" "
                        + "-a android.intent.action.MAIN "
                        + "-c android.intent.category.LAUNCHER "
                        + "| sed \"s|^|$U:L:|\"; "
                        + "pm list packages -f --user \"$U\" | sed \"s|^|$U:P:|\"; "
                        + "pm list packages -3 --user \"$U\" | sed \"s|^|$U:T:|\"; done; exit 0";
        return parseLaunchers(RootAccess.runText(cmd, 1024 * 1024));
    }

    static List<InstalledTarget> parseLaunchers(String raw) {
        Map<String, String> paths = new HashMap<>();
        Map<Integer, Set<String>> launchers = new LinkedHashMap<>(),
                thirdParty = new LinkedHashMap<>();
        for (String line : raw.split("\\r?\\n")) {
            String[] fields = line.trim().split(":", 3);
            if (fields.length != 3) continue;
            int user;
            try {
                user = Integer.parseInt(fields[0]);
                if (user < 0 || user > 99999) continue;
            } catch (NumberFormatException e) {
                continue;
            }
            String payload = fields[2].trim();
            if (fields[1].equals("P") && payload.startsWith("package:")) {
                int split = payload.lastIndexOf('=');
                if (split < 9) continue;
                String pkg = payload.substring(split + 1), path = payload.substring(8, split);
                if (GamePackage.isValid(pkg) && path.startsWith("/") && path.endsWith(".apk"))
                    paths.put(user + ":" + pkg, path);
            } else if (fields[1].equals("L")) {
                int split = payload.indexOf('/');
                if (split <= 0) continue;
                String pkg = payload.substring(0, split);
                if (GamePackage.isValid(pkg))
                    launchers.computeIfAbsent(user, ignored -> new LinkedHashSet<>()).add(pkg);
            } else if (fields[1].equals("T") && payload.startsWith("package:")) {
                String pkg = payload.substring(8);
                if (GamePackage.isValid(pkg))
                    thirdParty.computeIfAbsent(user, ignored -> new LinkedHashSet<>()).add(pkg);
            }
        }
        Set<Integer> users = new TreeSet<>(launchers.keySet());
        users.addAll(thirdParty.keySet());
        List<InstalledTarget> result = new ArrayList<>();
        for (int user : users) {
            Set<String> packages =
                    new LinkedHashSet<>(launchers.getOrDefault(user, Collections.emptySet()));
            // 部分分身空间只返回已安装的包名
            if (packages.isEmpty())
                packages.addAll(thirdParty.getOrDefault(user, Collections.emptySet()));
            for (String pkg : packages) {
                Target target = new Target(pkg, user);
                result.add(new InstalledTarget(target, paths.get(target.key())));
            }
        }
        return result;
    }
}
