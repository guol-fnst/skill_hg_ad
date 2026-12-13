package local.hongguo.swipe;

/** Pure scheduling policy; no screenshots or model work outside a confirmed ad. */
final class OcrGate {
    static final long INTERVAL_MS = 2500;
    static final long PROOF_MS = 1500;
    private String key = "";
    private long next = Long.MAX_VALUE;
    private long proofUntil;
    private boolean busy;
    private String dispatchedKey = "";
    private int failures;
    private int emptyResults;
    private int generation;
    private long lastStarted = -INTERVAL_MS;

    void update(String target, long now) {
        String incoming = target == null ? "" : target;
        if (key.equals(incoming)) return;
        key = incoming;
        generation++;
        busy = false;
        failures = emptyResults = 0;
        proofUntil = 0;
        next = key.isEmpty() || key.equals(dispatchedKey)
                ? Long.MAX_VALUE : Math.max(now, lastStarted + INTERVAL_MS);
    }
    int begin(long now) {
        if (key.isEmpty() || busy || now < next || key.equals(dispatchedKey)) return -1;
        busy = true;
        lastStarted = now;
        next = Long.MAX_VALUE;
        proofUntil = 0;
        return ++generation;
    }
    boolean current(int token, String target) { return token == generation && key.equals(target); }
    void finish(int token, boolean ready, int seconds, boolean failed, long now) {
        if (token != generation || !busy) return;
        busy = false;
        if (ready) {
            failures = 0;
            proofUntil = now + PROOF_MS;
            next = Math.max(proofUntil, lastStarted + INTERVAL_MS);
        } else {
            failures = failed ? Math.min(3, failures + 1) : 0;
            emptyResults = failed || seconds > 0 ? 0 : Math.min(4, emptyResults + 1);
            long delay = failed ? (failures == 1 ? 5000 : failures == 2 ? 15000 : 30000)
                    : seconds > 0 ? Math.max(INTERVAL_MS, Math.min(10_000, seconds * 1000L - 500))
                    : switch (emptyResults) {
                        case 2 -> 3500;
                        case 3 -> 5000;
                        case 4 -> 8000;
                        default -> INTERVAL_MS;
                    };
            next = now + delay;
        }
    }
    void markDispatched() {
        dispatchedKey = key;
        proofUntil = 0;
        next = Long.MAX_VALUE;
    }
    void leaveAd(long now) {
        dispatchedKey = "";
        update(null, now);
    }
    boolean proof(String target, long now) { return key.equals(target) && now < proofUntil; }
    long next() { return next; }
}
