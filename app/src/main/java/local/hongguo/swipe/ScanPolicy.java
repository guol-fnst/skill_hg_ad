package local.hongguo.swipe;

/** Throttle content events only. Gesture deadlines and OCR have their own schedules. */
final class ScanPolicy {
    private long dramaSince = -1;
    private String target;
    private long interval = 1000;

    void update(String pkg, Page.Read read, long now) {
        if (pkg == null || !pkg.equals(target) || read.kind() != Page.Kind.DRAMA) dramaSince = -1;
        target = pkg;
        if (read.kind() == Page.Kind.DRAMA) {
            if (dramaSince < 0) dramaSince = now;
            interval = now - dramaSince >= 30_000 ? 3000 : 2000;
        } else if (read.kind() == Page.Kind.WAIT && read.seconds() > 3) {
            // Return to fast checks for the final three seconds.
            interval = Math.min(read.seconds() > 10 ? 6000 : 2500, (read.seconds() - 3L) * 1000);
        } else {
            interval = read.ad() ? 600 : 1000;
        }
    }

    long next(String pkg, boolean scroll, long lastCheck, long now) {
        if (target != null && !target.equals(pkg)) return now;
        return Math.max(now, lastCheck + (scroll ? 250 : interval));
    }
}
