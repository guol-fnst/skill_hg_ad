package local.hongguo.swipe;

import java.util.function.Consumer;
import java.util.function.IntSupplier;

final class SwipePlan {
    static final long NO_CHECK = Long.MAX_VALUE;
    static final long RESULT_CHECK_MS = 350;
    static final long RESULT_WINDOW_MS = 2500;
    private static final long COUNTDOWN_RECHECK_MS = 1000;

    record Timing(long first, long retry, boolean variation) {}
    record Decision(int attempt, long nextCheck) {}
    private final Consumer<String> log;
    private final IntSupplier variation;
    private Page.Kind initialHint;
    private Page.Kind lastHint;
    private Timing timing;
    private String identity;
    private long firstAt;
    private long baseFirstAt;
    private long countdownEnd = NO_CHECK;
    private long retryAt = NO_CHECK;
    private long resultBy;
    private long checkAt;
    private boolean cancelled;
    private boolean inFlight;
    private boolean outcomePending;
    private int attempts;
    private int generation;

    SwipePlan(Consumer<String> log, IntSupplier variation) {
        this.log = log;
        this.variation = variation;
    }

    Decision observe(Page.Read read, boolean enabled, Timing saved, long now) {
        if (!enabled || read.kind() == Page.Kind.OUTSIDE) {
            cancel(enabled ? read.detail() : "总开关关闭");
            return idle();
        }
        if (read.kind() == Page.Kind.DRAMA) {
            if (initialHint != null) {
                log.accept("已确认返回正剧" + (attempts == 0 ? "，取消待执行手势" : "，本条已尝试 " + attempts + " 次"));
                clear();
            }
            return idle();
        }
        if (!read.ad()) {
            if (outcomePending && now >= resultBy) unresolved();
            long upcoming = outcomePending ? resultBy : NO_CHECK;
            if (initialHint != null && !cancelled && !inFlight) {
                if (attempts == 0 && now < firstAt) upcoming = Math.min(upcoming, firstAt);
                if (attempts == 1 && now < retryAt) upcoming = Math.min(upcoming, retryAt);
            }
            return new Decision(0, upcoming);
        }

        if (initialHint == null) start(read, saved, now);
        if (cancelled) return idle();
        if (!identity.isEmpty() && !read.identity().isEmpty() && !identity.equals(read.identity())) {
            cancel("素材或窗口已变化，同一条广告无法确认");
            return idle();
        }
        if (initialHint == Page.Kind.READY && read.kind() == Page.Kind.WAIT) {
            cancel("直接可滑提示变为等待，当前广告连续性无法确认");
            return idle();
        }
        if (lastHint != read.kind()) {
            lastHint = read.kind();
            log.accept("提示变为" + Page.hintName(lastHint));
        }
        if (inFlight) return idle();

        boolean same = sameAd(read);
        boolean retryDue = attempts == 1 && now >= retryAt && same;
        if (outcomePending && (now >= checkAt || retryDue)) {
            outcomePending = false;
            log.accept(same ? "手势后仍在同一条广告" : "手势后仍识别到广告，素材标识不完整");
        }
        if (attempts == 0) return firstSwipe(read, now);
        if (retryDue) return due(retryAt, now);
        long next = outcomePending ? checkAt : NO_CHECK;
        if (attempts == 1 && now < retryAt) next = Math.min(next, retryAt);
        return new Decision(0, next);
    }

    private Decision firstSwipe(Page.Read read, long now) {
        if (read.kind() == Page.Kind.READY) return due(baseFirstAt, now);

        if (read.seconds() > 0) {
            if (countdownEnd == NO_CHECK) {
                countdownEnd = now + read.seconds() * 1000L;
                firstAt = Math.max(baseFirstAt, countdownEnd + 500);
            }
            if (now >= firstAt) return new Decision(0, now + COUNTDOWN_RECHECK_MS);
        }
        return due(firstAt, now);
    }

    private void start(Page.Read read, Timing saved, long now) {
        initialHint = lastHint = read.kind();
        identity = read.identity();
        timing = saved;
        baseFirstAt = firstAt = now + (initialHint == Page.Kind.WAIT ? delay(timing.first) : 0);
        log.accept("识别" + Page.hintName(initialHint) + "，" + read.detail()
                + "，首次设置 " + timing.first + " ms，补滑设置 " + timing.retry
                + " ms，时间浮动" + (timing.variation ? "开启" : "关闭")
                + "，首次基准等待 " + (firstAt - now) + " ms");
    }

    private boolean sameAd(Page.Read read) {
        return !identity.isEmpty() && identity.equals(read.identity());
    }

    private long delay(long base) {
        return Math.max(0, base + (timing.variation ? variation.getAsInt() : 0));
    }

    private Decision due(long when, long now) {
        return when <= now ? new Decision(attempts + 1, NO_CHECK) : new Decision(0, when);
    }

    private Decision idle() { return new Decision(0, NO_CHECK); }

    int sent(int attempt) {
        attempts = attempt;
        inFlight = true;
        log.accept("发送第 " + attempts + " 次上滑");
        return generation;
    }

    void finished(int token, long now) {
        if (token != generation || !inFlight) return;
        inFlight = false;
        if (cancelled) return;
        outcomePending = true;
        checkAt = now + RESULT_CHECK_MS;
        resultBy = now + RESULT_WINDOW_MS;
        if (initialHint == Page.Kind.WAIT && attempts == 1 && !identity.isEmpty()) {
            retryAt = now + delay(timing.retry);
            log.accept("补滑复核等待 " + (retryAt - now) + " ms");
        } else if (initialHint == Page.Kind.WAIT && attempts == 1) {
            log.accept("素材标识不足，无法确认同一条广告");
        }
    }

    long nextAfterGesture() {
        if (!outcomePending) return NO_CHECK;
        return Math.min(checkAt, retryAt);
    }

    private void unresolved() {
        outcomePending = false;
        log.accept("手势后页面仍无法确认，保留本条广告状态");
    }

    void cancel(String reason) {
        if (initialHint == null || cancelled) return;
        cancelled = true;
        outcomePending = false;
        log.accept("已取消本条广告待执行动作，" + reason);
    }

    private void clear() {
        generation++;
        attempts = 0;
        initialHint = null;
        cancelled = false;
        inFlight = false;
        outcomePending = false;
        countdownEnd = NO_CHECK;
        retryAt = NO_CHECK;
    }
}
