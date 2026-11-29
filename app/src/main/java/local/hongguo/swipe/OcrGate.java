package local.hongguo.swipe;

/** Pure scheduling policy; no screenshots or model work outside a confirmed ad. */
final class OcrGate {
    static final long INTERVAL_MS = 2500;
    static final long PROOF_MS = 1500;
    private String key = "";
    private long next = Long.MAX_VALUE;
    private long proofUntil;
    private boolean busy;
    private boolean recognized;
    private int failures;
    private int generation;
    private long lastStarted = -INTERVAL_MS;

    void update(String target, long now) {
        String incoming = target == null ? "" : target;
        if (key.equals(incoming)) return;
        key = incoming;
        generation++;
        busy = recognized = false;
        failures = 0;
        proofUntil = 0;
        next = key.isEmpty() ? Long.MAX_VALUE : Math.max(now, lastStarted + INTERVAL_MS);
    }
    int begin(long now) {
        if (key.isEmpty() || busy || recognized || now < next) return -1;
        busy = true;
        lastStarted = now;
        next = Long.MAX_VALUE;
        return generation;
    }
    boolean current(int token, String target) { return token == generation && key.equals(target); }
    void finish(int token, boolean ready, int seconds, boolean failed, long now) {
        if (token != generation) return;
        busy = false;
        recognized = ready;
        if (ready) {
            proofUntil = now + PROOF_MS;
            next = Long.MAX_VALUE;
        } else {
            failures = failed ? Math.min(3, failures + 1) : 0;
            long delay = failed ? (failures == 1 ? 5000 : failures == 2 ? 15000 : 30000)
                    : seconds > 0 ? Math.max(INTERVAL_MS, Math.min(10_000, seconds * 1000L - 500)) : INTERVAL_MS;
            next = now + delay;
        }
    }
    boolean proof(String target, long now) { return recognized && key.equals(target) && now < proofUntil; }
    long next() { return next; }
}
