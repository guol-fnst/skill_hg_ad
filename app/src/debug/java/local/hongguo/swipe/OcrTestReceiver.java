package local.hongguo.swipe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Only shell/system callers holding DUMP can start the no-gesture benchmark. */
public final class OcrTestReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (SwipeService.current == null) return;
        if ("status".equals(intent.getStringExtra("mode"))) {
            setResultCode(1);
            setResultData(SwipeService.current.benchmarkStatus());
            return;
        }
        if ("abort".equals(intent.getStringExtra("mode"))) { SwipeService.current.abortBenchmark(); return; }
        if ("hold".equals(intent.getStringExtra("mode"))) { SwipeService.current.pauseForBenchmark(); return; }
        if ("resume".equals(intent.getStringExtra("mode"))) { SwipeService.current.resumeAfterBenchmark(); return; }
        SwipeService.current.startBenchmark(intent.getStringExtra("mode"),
                intent.getIntExtra("seconds", 180), intent.getStringExtra("label"));
    }
}
