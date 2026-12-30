package moe.wsd.arcsave.settings;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class UpdatePolicy {
    private static final Pattern APK =
            Pattern.compile(
                    "ArcSaveEditor-([0-9]{1,9}\\.[0-9]{1,9}\\.[0-9]{1,9})"
                            + "(?:-ci-([1-9][0-9]*))?-(?:arm64|universal)\\.apk");

    static String version(String name, long run) {
        Matcher matcher = APK.matcher(name);
        if (!matcher.matches()) return null;
        String expectedRun = run == 0 ? null : Long.toString(run);
        return Objects.equals(expectedRun, matcher.group(2)) ? matcher.group(1) : null;
    }

    static boolean newer(String installed, String available, long installedRun, long availableRun) {
        String[] installedParts = installed.split("\\."), availableParts = available.split("\\.");
        for (int i = 0; i < 3; i++) {
            int diff =
                    Integer.compare(
                            Integer.parseInt(availableParts[i]),
                            Integer.parseInt(installedParts[i]));
            if (diff != 0) return diff > 0;
        }
        return availableRun > installedRun;
    }

    static boolean safeRedirect(URL url) {
        String host = url.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(url.getProtocol())
                && url.getUserInfo() == null
                && (url.getPort() == -1 || url.getPort() == 443)
                && (host.equals("github.com")
                        || host.endsWith(".githubusercontent.com")
                        || host.endsWith(".blob.core.windows.net"));
    }

    static File pendingApk(File cacheDir, String name, long size) {
        if (name == null || !name.matches("update-[A-Za-z0-9_-]+\\.apk") || size <= 0) return null;
        File file = new File(new File(cacheDir, "updates"), name);
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return null;
        return file.length() == size ? file : null;
    }

    static boolean matchesPackage(
            String expectedPackage,
            String actualPackage,
            String expectedVersion,
            String actualVersion,
            long installedCode,
            long actualCode,
            String signer,
            String actualSigner) {
        return expectedPackage.equals(actualPackage)
                && expectedVersion.equals(actualVersion)
                && actualCode >= installedCode
                && signer != null
                && signer.equals(actualSigner);
    }
}
