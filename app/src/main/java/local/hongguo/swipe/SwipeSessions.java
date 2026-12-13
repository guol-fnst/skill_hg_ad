package local.hongguo.swipe;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/** Keeps cancellation history per app and requires two matching reads before dispatch. */
final class SwipeSessions {
    private static final long SWITCH_RECHECK_MS = 100;
    private final Map<String, SwipePlan> plans = new HashMap<>();
    private final Consumer<String> log;
    private final IntSupplier variation;
    private String activePackage;

    SwipeSessions(Consumer<String> log, IntSupplier variation) {
        this.log = log;
        this.variation = variation;
    }

    SwipePlan current() { return plans.get(activePackage); }

    SwipePlan.Decision observe(String pkg, Page.Read read, boolean enabled, SwipePlan.Timing timing, long now) {
        if (pkg != null && !pkg.equals(activePackage)) {
            if (activePackage != null) {
                current().cancel("切换到 " + pkg);
                log.accept("切换目标应用（" + activePackage + " → " + pkg + "）");
            }
            activePackage = pkg;
            plans.computeIfAbsent(pkg, key -> new SwipePlan(log, variation));
        }
        SwipePlan plan = current();
        return plan == null ? new SwipePlan.Decision(0, SwipePlan.NO_CHECK)
                : plan.observe(read, enabled, timing, now);
    }

    SwipePlan.Decision recheck(String pkg, Page.Read read, boolean enabled, SwipePlan.Timing timing, long now) {
        boolean sameApp = pkg != null && pkg.equals(activePackage);
        SwipePlan.Decision decision = observe(pkg, read, enabled, timing, now);
        // A ready ad in the new app may never emit another event. Start a fresh check pair.
        if (!sameApp && decision.attempt() > 0) {
            return new SwipePlan.Decision(0, now + SWITCH_RECHECK_MS);
        }
        return decision;
    }

    void cancelAll(String reason) {
        for (SwipePlan plan : plans.values()) plan.cancel(reason);
    }
}
