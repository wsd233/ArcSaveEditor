package moe.wsd.arcsave.ui;

final class TapGuard {
    static final class Gesture {
        private boolean dragged;
        private boolean scrolling;

        void begin(boolean inMotion) {
            scrolling = inMotion;
            dragged = false;
        }

        void move(float distance, float touchSlop, boolean inMotion) {
            scrolling |= inMotion;
            dragged |= distance > touchSlop;
        }

        boolean blocksTap(boolean allowControlDrag) {
            return scrolling || (dragged && !allowControlDrag);
        }
    }

    private final long intervalMs;

    TapGuard() {
        this(250);
    }

    static TapGuard unthrottled() {
        return new TapGuard(0);
    }

    private TapGuard(long intervalMs) {
        this.intervalMs = intervalMs;
    }

    private long lastTap = -1;

    boolean accept(long now, boolean scrolling) {
        if (scrolling || (lastTap >= 0 && now - lastTap < intervalMs)) return false;
        lastTap = now;
        return true;
    }
}
