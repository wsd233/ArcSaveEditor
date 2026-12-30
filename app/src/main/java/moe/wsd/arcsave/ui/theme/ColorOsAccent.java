package moe.wsd.arcsave.ui.theme;

// ColorOS 的 material_color_value 存放配色方案编号
final class ColorOsAccent {
    private ColorOsAccent() {}

    static boolean custom(long selector) {
        return ((selector >>> 16) & 0xff) == 2;
    }

    static int parse(String raw) {
        if (raw == null) return 0;
        String value = raw.trim();
        try {
            if (value.startsWith("#") || value.regionMatches(true, 0, "0x", 0, 2)) {
                String hex = value.substring(value.startsWith("#") ? 1 : 2);
                if (hex.length() != 6 && hex.length() != 8) return 0;
                long rgb = Long.parseLong(hex, 16);
                if (rgb < 0) return 0;
                return opaque(hex.length() == 6 ? rgb | 0xff000000L : rgb);
            }
            return opaque(Long.parseLong(value));
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    private static int opaque(long color) {
        if (color < Integer.MIN_VALUE || color > 0xffffffffL) return 0;
        return ((int) color >>> 24) == 255 ? (int) color : 0;
    }

    // 自定义颜色缺失时，系统可能返回首个预设色
    static int choose(int local, int settings, int firstPreset, int systemUi) {
        if (opaque(local) != 0) return local;
        if (settings != firstPreset && opaque(settings) != 0) return settings;
        return opaque(systemUi);
    }
}
