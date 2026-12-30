package moe.wsd.arcsave.games;

public final class GamePackage {
    public static final String DEFAULT = "moe.low.arc";

    private GamePackage() {}

    public static boolean isValid(String pkg) {
        return pkg != null
                && pkg.length() <= 255
                && pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");
    }

    public static boolean isStandaloneC(String pkg, String version) {
        return DEFAULT.equals(pkg)
                && version != null
                && version.toLowerCase(java.util.Locale.ROOT).endsWith("c");
    }
}
