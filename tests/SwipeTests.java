package local.hongguo.swipe;

import java.io.BufferedReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class SwipeTests {
    private static final SwipePlan.Timing DEFAULT = new SwipePlan.Timing(4500, 5500, false);
    private static final Page.Read READY = new Page.Read(Page.Kind.READY, "ad-a", "");
    private static final Page.Read WAIT = new Page.Read(Page.Kind.WAIT, "ad-a", "");
    private static final Page.Read DRAMA = new Page.Read(Page.Kind.DRAMA, "", "");
    private static final Page.Read UNKNOWN = Page.Read.unknown("节点不可读");
    private final List<String> log = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        SwipeTests tests = new SwipeTests();
        tests.recognition();
        tests.landscapeRecognition();
        tests.ocrAdmission();
        tests.ocrScheduling();
        tests.scanIntervals();
        tests.emptyOcrBackoff();
        tests.direct();
        tests.waitAndReturn();
        tests.countdownFirstSwipe();
        tests.crossAppPlanIsolation();
        tests.switchDuringRecheck();
        tests.switchDuringGesture();
        tests.retry();
        tests.incompletePage();
        tests.cancelOnSwitch();
        tests.cancelOnOff();
        tests.doNotRetryWithoutSameCreative();
        tests.parametersApplyToNextAd();
        System.out.println("通过 18 组识别与手势状态测试");
        tests.releaseVersions();
        System.out.println("通过更新版本比较测试");
        for (String fixture : args) tests.replay(Path.of(fixture));
    }

    private void recognition() {
        Page.Node marker = node(1, 2, .06, "", "广告");
        Page.Node ready = node(1, 3, .97, " 上滑　继续观看短剧 ", "");
        Page.Node wait = node(1, 3, .97, "８ 秒后可继续上滑观看短剧", "");
        Page.Node creativeA = node(1, 2, .78, "", "素材 A");
        Page.Node creativeB = node(1, 2, .82, "", "素材 B");
        Page.Read shortAd = read(marker, ready, creativeA, creativeB);
        Page.Read waitingAd = read(marker, wait, creativeA, creativeB);
        expect(shortAd.kind(), Page.Kind.READY);
        expect(waitingAd.kind(), Page.Kind.WAIT);
        expect(waitingAd.identity(), shortAd.identity());
        expect(read(ready).kind(), Page.Kind.UNKNOWN);
        expect(read(node(1, 4, .06, "", "广告"), ready).kind(), Page.Kind.UNKNOWN);
        expect(read(marker).kind(), Page.Kind.UNKNOWN);
        expect(read(marker, node(9, 3, .98, "上滑继续观看短剧", "")).kind(), Page.Kind.UNKNOWN);
        expect(read(marker, node(1, 3, .5, "上滑继续观看短剧", "")).kind(), Page.Kind.UNKNOWN);
        expect(read(marker, node(1, 3, .97, "好几秒后上滑观看短剧", "")).kind(), Page.Kind.UNKNOWN);
        expect(read(marker, ready, wait).kind(), Page.Kind.UNKNOWN);
        expect(Page.classify(List.of(marker, ready), false, 1, false).kind(), Page.Kind.UNKNOWN);
        expect(read(node(-1, -1, .93, "选集", ""), node(-1, -1, .06, "第4集", "")).kind(), Page.Kind.DRAMA);
    }

    private void landscapeRecognition() {
        Page.Node marker = new Page.Node(1, 2, .89, .11, "", "广告", true, true);
        Page.Node prompt = new Page.Node(1, 2, .73, .11, "", "上滑继续观看剧集", true, true);
        Page.Node otherCard = new Page.Node(9, 2, .73, .11, "上滑继续观看剧集", "", true, true);
        Page.Node waiting = new Page.Node(1, 2, .73, .11, "4秒后可继续上滑观看剧集", "", true, true);
        Page.Node speed = new Page.Node(1, 2, .5, .12, "倍速", "", true, true);
        Page.Node wrongPosition = new Page.Node(1, 2, .48, .11, "上滑继续观看剧集", "", true, true);
        Page.Read ready = Page.classify(List.of(marker, prompt), true, 1, true);
        expect(ready.kind(), Page.Kind.READY);
        expect(Page.classify(List.of(marker, prompt), true, 1, false).kind(), Page.Kind.UNKNOWN);
        Page.Read markerOnly = Page.classify(List.of(marker), true, 1, true);
        expect(markerOnly.kind(), Page.Kind.UNKNOWN);
        expect(markerOnly.detail().contains("滑动提示：未读到"), true);
        expect(markerOnly.detail().contains("广告标记：已匹配"), true);
        for (Page.Node rejected : List.of(
                new Page.Node(-1, -1, .879, .111, "", "广告", true, true),
                new Page.Node(1, 2, .879, .111, "", "广告", true, false),
                new Page.Node(1, 2, .879, .8, "", "广告", true, true))) {
            Page.Read rejectedRead = Page.classify(List.of(rejected), true, 1086, true);
            expect(rejectedRead.kind(), Page.Kind.UNKNOWN);
            String reason = rejected.card() < 0 ? "无卡片归属"
                    : !rejected.inMedia() ? "不在媒体容器内" : "不在顶部30%区域";
            expect(rejectedRead.detail().contains(reason), true);
            expect(rejectedRead.detail().contains("x=0.879"), true);
        }
        expect(Page.classify(List.of(prompt), true, 1, true).kind(), Page.Kind.UNKNOWN);
        expect(Page.classify(List.of(marker, otherCard), true, 1, true).kind(), Page.Kind.UNKNOWN);
        Page.Read waitingRead = Page.classify(List.of(marker, waiting), true, 1, true);
        expect(waitingRead.kind(), Page.Kind.UNKNOWN);
        expect(waitingRead.detail().contains("有上滑文字，文案不匹配"), true);
        Page.Read wrongPositionRead = Page.classify(List.of(marker, wrongPosition), true, 1, true);
        expect(wrongPositionRead.kind(), Page.Kind.UNKNOWN);
        expect(wrongPositionRead.detail().contains("位置或层级不符"), true);
        expect(Page.classify(List.of(marker, prompt, speed), true, 1, true).kind(), Page.Kind.UNKNOWN);
        SwipePlan plan = plan();
        plan.finished(plan.sent(check(plan, ready, 100).attempt()), 300);
        expect(check(plan, ready, 900).attempt(), 0);
    }

    private void ocrAdmission() {
        Page.Node ad = new Page.Node(1, 2, .879, .111, "", "广告", true, true);
        Page.Node title = new Page.Node(1, 2, .5, .78, "", "番茄免费小说", true, true);
        List<Page.Node> nodes = List.of(ad, title);
        expect(Page.ocrAd(nodes, true, 1086, true).identity(), "1086\n番茄免费小说");
        expect(Page.classify(nodes, true, 1086, true).kind(), Page.Kind.UNKNOWN);
        expect(Page.ocrAd(nodes, false, 1086, true) == null, true);
        expect(Page.ocrAd(nodes, true, 1086, false) == null, true);
        expect(Page.ocrAd(List.of(ad), true, 1086, true) == null, true);
        expect(Page.ocrAd(List.of(title), true, 1086, true) == null, true);
        expect(Page.ocrAd(List.of(ad, ad, title), true, 1086, true) == null, true);
        expect(Page.ocrAd(List.of(ad, node(1, 9, .78, "", "素材")), true, 1086, true) == null, true);
        expect(Page.ocrAd(List.of(new Page.Node(1, 2, .88, .11, "", "广告", true, false), title),
                true, 1086, true) == null, true);
        expect(Page.ocrReady(" 上滑 继续观看剧集 "), true);
        expect(Page.ocrReady("9秒后可继续上滑观看剧集"), false);
        expect(Page.ocrReady("广告"), false);
        expect(Page.ocrReady("上滑查看更多商品"), false);
        expect(OcrText.ready("公上滑继续观看剧集广告v"), true);
        expect(OcrText.ready("会上滑继续观看剧集"), true);
        expect(OcrText.ready("广告\n上滑继续观看剧集"), true);
        expect(OcrText.ready("公上滑续观着剧集广告v"), false);
        expect(OcrText.ready("8秒后上滑继续观看剧集广告v"), false);
        expect(OcrText.ready("不可上滑继续观看剧集"), false);
        expect(OcrText.ready("公上滑查看更多商品广告v"), false);
        // Actual OCR output on the landscape hint: 续/看/滑 are frequently misread.
        expect(OcrText.readyLoose("上滑继绫观者剧集"), true);
        expect(OcrText.readyLoose("上滑继绩观春剧集"), true);
        expect(OcrText.readyLoose("上澄继续观看剧集"), true);
        expect(OcrText.readyLoose("参上滑继续观看剧集"), true);
        expect(OcrText.readyLoose("全上滑继续观香剧集广告v"), true);
        expect(OcrText.readyLoose("上滑继续观看剧集"), true);
        expect(OcrText.readyLoose("9秒后可继续上滑观看剧集"), false);
        expect(OcrText.readyLoose("不可上滑继续观看剧集"), false);
        expect(OcrText.readyLoose("上滑不能观看剧集"), false);
        expect(OcrText.readyLoose("上滑禁止观看剧集"), false);
        expect(OcrText.readyLoose("上滑暂停观看剧集"), false);
        expect(OcrText.readyLoose("上滑查看更多商品"), false);
        expect(OcrText.readyLoose("上滑继续观春剧集"), true);
        expect(OcrText.readyLoose("上滑继绫观者剧集 | 辅助：上滑继绩观春剧集"), false);
        expect(OcrText.seconds("7s后可继续上滑观看"), 7);
        expect(OcrText.seconds("５秒后可继续上滑观看"), 5);
        expect(OcrText.seconds("2S后可继续上滑观着"), 2);
        expect(OcrText.seconds("7s商品促销"), 0);
        expect(OcrText.seconds("上滑继续观看剧集"), 0);
        expect(OcrText.waitingShape("继续上滑观春"), true);
        expect(OcrText.waitingShape("上滑继续观春剧集"), false);
        List<Page.Node> drama = List.of(node(1, 2, .93, "选集", ""), node(1, 2, .93, "倍速", ""));
        expect(Page.classify(drama, true, 1, true).kind(), Page.Kind.DRAMA);
        expect(Page.classify(drama, true, 1, false).kind(), Page.Kind.UNKNOWN);
        Page.Node copyright = new Page.Node(1, 3, .5, .086,
                "（番茄）微短剧备字（2026）第384988号", "", true, false, Page.HONGGUO + ":id/hob");
        expect(Page.classify(List.of(copyright), true, 1, true).kind(), Page.Kind.DRAMA);
        expect(Page.classify(List.of(copyright), true, 1, false).kind(), Page.Kind.UNKNOWN);
        expect(Page.classify(List.of(copyright, ad), true, 1, true).kind(), Page.Kind.UNKNOWN);
        expect(Page.ocrAd(List.of(copyright, ad, title), true, 1, true) == null, true);
        expect(Page.classify(List.of(new Page.Node(1, 3, .5, .086, copyright.text(), "", true, false)),
                true, 1, true).kind(), Page.Kind.UNKNOWN);
    }

    private void ocrScheduling() {
        OcrGate gate = new OcrGate();
        expect(gate.begin(0), -1);
        gate.update("ad-a", 100);
        int token = gate.begin(100);
        expect(token >= 0, true);
        expect(gate.begin(200), -1); // Never queue overlapping recognition.
        gate.finish(token, false, 20, false, 300);
        expect(gate.next(), 10300L); // Countdown backoff is capped at ten seconds.
        expect(gate.begin(10299), -1);
        token = gate.begin(10300);
        gate.finish(token, true, 0, false, 10500);
        expect(gate.proof("ad-a", 10500), true);
        expect(gate.proof("ad-b", 10500), false);
        expect(gate.proof("ad-a", 12000), false);
        expect(gate.next(), 12800L);
        expect(gate.begin(12799), -1);
        int retryToken = gate.begin(12800);
        expect(retryToken >= 0 && retryToken != token, true);
        gate.finish(token, true, 0, false, 12850);
        expect(gate.proof("ad-a", 12850), false);
        gate.finish(retryToken, true, 0, false, 13000);
        gate.markDispatched();
        expect(gate.proof("ad-a", 13001), false);
        expect(gate.begin(50000), -1);
        gate.update(null, 50000);
        gate.update("ad-a", 50100);
        expect(gate.begin(50100), -1); // A temporary loss of nodes does not rearm a dispatched ad.
        gate.leaveAd(50100);
        gate.update("ad-a", 50100);
        expect(gate.current(retryToken, "ad-a"), false);
        token = gate.begin(50100);
        gate.finish(token, false, 0, true, 50200);
        expect(gate.next(), 55200L);
        token = gate.begin(55200);
        gate.finish(token, false, 0, true, 55300);
        expect(gate.next(), 70300L);
        token = gate.begin(70300);
        gate.finish(token, false, 0, true, 70400);
        expect(gate.next(), 100400L);
        gate.update(null, 70400);
        expect(gate.next(), Long.MAX_VALUE);
        OcrGate changing = new OcrGate();
        changing.update("ad-a", 100);
        changing.begin(100);
        changing.update("ad-b", 200);
        expect(changing.next(), 2600L);
        expect(changing.begin(2599), -1);
        expect(changing.begin(2600) >= 0, true);
    }

    private void scanIntervals() {
        ScanPolicy policy = new ScanPolicy();
        String pkg = Page.HONGGUO;
        policy.update(pkg, DRAMA, 0);
        expect(policy.next(pkg, false, 0, 50), 2000L);
        policy.update(pkg, DRAMA, 30000);
        expect(policy.next(pkg, false, 30000, 30100), 33000L);
        expect(policy.next(Page.TOMATO, false, 30000, 30100), 30100L);
        policy.update(pkg, new Page.Read(Page.Kind.WAIT, "a", "", 30), 31000);
        expect(policy.next(pkg, false, 31000, 31100), 37000L);
        expect(policy.next(pkg, true, 31000, 31100), 31250L);
        policy.update(pkg, new Page.Read(Page.Kind.WAIT, "a", "", 4), 32000);
        expect(policy.next(pkg, false, 32000, 32100), 33000L);
        policy.update(pkg, new Page.Read(Page.Kind.WAIT, "a", "", 3), 33000);
        expect(policy.next(pkg, false, 33000, 33100), 33600L);
        policy.update(pkg, DRAMA, 34000);
        expect(policy.next(pkg, false, 34000, 34100), 36000L);
    }

    private void emptyOcrBackoff() {
        OcrGate gate = new OcrGate();
        gate.update("a", 0);
        long now = 0;
        for (long delay : new long[]{2500, 3500, 5000, 8000, 8000}) {
            gate.finish(gate.begin(now), false, 0, false, now);
            now += delay;
            expect(gate.next(), now);
        }
        gate.finish(gate.begin(now), false, 5, false, now);
        now += 4500;
        expect(gate.next(), now);
        gate.finish(gate.begin(now), false, 0, false, now);
        expect(gate.next(), now + 2500);
        gate.update("b", now + 3000);
        gate.finish(gate.begin(now + 3000), false, 0, false, now + 3000);
        expect(gate.next(), now + 5500);
    }

    private void direct() {
        SwipePlan plan = plan();
        expect(check(plan, READY, 100).attempt(), 1);
        int token = plan.sent(1);
        plan.finished(token, 300);
        expect(check(plan, READY, 700).attempt(), 0);
        expect(log.stream().anyMatch(line -> line.contains("仍在同一条广告")), true);
        expect(check(plan, UNKNOWN, 750).attempt(), 0);
        expect(check(plan, READY, 10000).attempt(), 0);
    }

    private void waitAndReturn() {
        SwipePlan plan = plan();
        expect(check(plan, WAIT, 100).nextCheck(), 4600L);
        expect(check(plan, WAIT, 1500).nextCheck(), 4600L);
        expect(check(plan, READY, 3200).nextCheck(), 4600L);
        expect(check(plan, WAIT, 4600).attempt(), 1);
        int token = plan.sent(1);
        plan.finished(token, 4800);
        expect(check(plan, DRAMA, 5000).nextCheck(), SwipePlan.NO_CHECK);
        expect(log.stream().anyMatch(line -> line.contains("返回正剧")), true);
        expect(check(plan, READY, 10300).attempt(), 1);
    }

    private void countdownFirstSwipe() {
        // A long countdown pushes the first swipe to just after it ends (max with the user wait).
        SwipePlan longAd = plan();
        expect(check(longAd, new Page.Read(Page.Kind.WAIT, "ad-a", "", 8), 100).nextCheck(), 8600L);
        expect(check(longAd, new Page.Read(Page.Kind.WAIT, "ad-a", "", 2), 6000).nextCheck(), 8600L);
        expect(check(longAd, new Page.Read(Page.Kind.WAIT, "ad-a", "", 0), 8600).attempt(), 1);
        // A countdown shorter than the configured first wait keeps the user's first wait.
        SwipePlan shortAd = plan();
        expect(check(shortAd, new Page.Read(Page.Kind.WAIT, "ad-a", "", 2), 100).nextCheck(), 4600L);
        // Re-reading the SAME remaining-seconds value must not keep pushing the first swipe later.
        SwipePlan stale = plan();
        expect(check(stale, new Page.Read(Page.Kind.WAIT, "ad-a", "", 5), 0).nextCheck(), 5500L);
        expect(check(stale, new Page.Read(Page.Kind.WAIT, "ad-a", "", 5), 5000).nextCheck(), 5500L);
        expect(check(stale, new Page.Read(Page.Kind.WAIT, "ad-a", "", 2), 5500).nextCheck(), 6500L);
        expect(check(stale, new Page.Read(Page.Kind.WAIT, "ad-a", "", 2), 6000).attempt(), 0);
        expect(check(stale, READY, 6100).attempt(), 1);

        SwipePlan readyEarly = plan();
        expect(check(readyEarly, new Page.Read(Page.Kind.WAIT, "ad-a", "", 8), 100).nextCheck(), 8600L);
        expect(check(readyEarly, READY, 4600).attempt(), 1);
        // Rewriting the detail (fallback window check) must not drop the countdown or identity.
        Page.Read wait = new Page.Read(Page.Kind.WAIT, "ad-a", "原始描述", 10);
        Page.Read rewritten = wait.withDetail("通过活动窗口核对，原始描述");
        expect(rewritten.seconds(), 10);
        expect(rewritten.identity(), "ad-a");
        expect(rewritten.kind(), Page.Kind.WAIT);
        SwipePlan fallback = plan();
        expect(check(fallback, rewritten, 100).nextCheck(), 10600L);
    }

    private void crossAppPlanIsolation() {
        // Each app gets its own independent plan; cancelling one must not affect the other.
        SwipePlan red = plan();
        SwipePlan tomato = plan();
        expect(check(red, new Page.Read(Page.Kind.WAIT, "red-ad", "", 2), 100).nextCheck(), 4600L);
        expect(check(tomato, new Page.Read(Page.Kind.WAIT, "tom-ad", "", 2), 100).nextCheck(), 4600L);
        // Leaving Red cancels only Red's plan; the cancelled state persists on return (no re-swipe).
        red.cancel("切换到 com.dragon.read");
        expect(check(red, new Page.Read(Page.Kind.READY, "red-ad", ""), 5000).attempt(), 0);
        // Tomato's plan is untouched and still swipes its own ad.
        expect(check(tomato, new Page.Read(Page.Kind.READY, "tom-ad", ""), 5000).attempt(), 1);
    }

    private void switchDuringRecheck() {
        SwipeSessions sessions = new SwipeSessions(log::add, () -> 0);
        expect(sessions.observe(Page.HONGGUO, READY, true, DEFAULT, 100).attempt(), 1);
        SwipePlan.Decision changed = sessions.recheck(Page.TOMATO, READY, true, DEFAULT, 110);
        expect(changed.attempt(), 0);
        expect(changed.nextCheck(), 210L);
        // No further accessibility event is needed to start the new check pair.
        expect(sessions.observe(Page.TOMATO, READY, true, DEFAULT, changed.nextCheck()).attempt(), 1);
        expect(sessions.recheck(Page.TOMATO, READY, true, DEFAULT, 220).attempt(), 1);
        expect(sessions.observe(Page.HONGGUO, READY, true, DEFAULT, 300).attempt(), 0);

        sessions = new SwipeSessions(log::add, () -> 0);
        sessions.observe(Page.TOMATO, READY, true, DEFAULT, 100);
        Page.Read countdown = new Page.Read(Page.Kind.WAIT, "red-ad", "", 10);
        SwipePlan.Decision waiting = sessions.recheck(Page.HONGGUO, countdown, true, DEFAULT, 110);
        expect(waiting.attempt(), 0);
        expect(waiting.nextCheck(), 10610L);
    }

    private void switchDuringGesture() {
        SwipeSessions sessions = new SwipeSessions(log::add, () -> 0);
        sessions.observe(Page.HONGGUO, READY, true, DEFAULT, 100);
        expect(sessions.recheck(Page.HONGGUO, READY, true, DEFAULT, 110).attempt(), 1);
        SwipePlan sent = sessions.current();
        int token = sent.sent(1);
        expect(sessions.observe(Page.TOMATO, WAIT, true, DEFAULT, 150).nextCheck(), 4650L);
        sent.finished(token, 310);
        expect(sent.nextAfterGesture(), SwipePlan.NO_CHECK);
        expect(sessions.observe(Page.TOMATO, WAIT, true, DEFAULT, 4650).attempt(), 1);
        expect(sessions.observe(Page.HONGGUO, READY, true, DEFAULT, 4700).attempt(), 0);
        expect(sessions.current() == sent, true);
    }

    private void retry() {
        SwipePlan plan = plan();
        check(plan, WAIT, 100);
        expect(check(plan, WAIT, 4600).attempt(), 1);
        int token = plan.sent(1);
        expect(check(plan, WAIT, 10000).attempt(), 0);
        plan.finished(token, 10200);
        expect(check(plan, WAIT, 10550).nextCheck(), 15700L);
        expect(check(plan, READY, 15699).attempt(), 0);
        expect(check(plan, READY, 15700).attempt(), 2);
        plan.finished(plan.sent(2), 15900);
        expect(check(plan, READY, 30000).attempt(), 0);
    }

    private void incompletePage() {
        SwipePlan plan = plan();
        check(plan, WAIT, 100);
        expect(check(plan, UNKNOWN, 3000).nextCheck(), 4600L);
        expect(check(plan, UNKNOWN, 4600).attempt(), 0);
        expect(check(plan, WAIT, 4700).attempt(), 1);
        plan.finished(plan.sent(1), 4900);
        expect(check(plan, UNKNOWN, 5250).attempt(), 0);
        expect(check(plan, UNKNOWN, 7400).nextCheck(), 10400L);
        expect(log.stream().anyMatch(line -> line.contains("保留本条广告状态")), true);
        expect(check(plan, UNKNOWN, 10400).attempt(), 0);
        expect(check(plan, READY, 10410).attempt(), 2);
    }

    private void cancelOnSwitch() {
        SwipePlan plan = plan();
        check(plan, WAIT, 100);
        expect(check(plan, Page.Read.outside("切换应用"), 1500).nextCheck(), SwipePlan.NO_CHECK);
        expect(check(plan, READY, 4600).attempt(), 0);
        check(plan, DRAMA, 4700);
        expect(check(plan, READY, 5000).attempt(), 1);
    }

    private void cancelOnOff() {
        SwipePlan plan = plan();
        check(plan, WAIT, 100);
        int token = plan.sent(check(plan, WAIT, 4600).attempt());
        expect(plan.observe(READY, false, DEFAULT, 4700).nextCheck(), SwipePlan.NO_CHECK);
        plan.finished(token, 4800);
        expect(plan.nextAfterGesture(), SwipePlan.NO_CHECK);
        expect(check(plan, WAIT, 10300).attempt(), 0);
    }

    private void doNotRetryWithoutSameCreative() {
        for (String identity : List.of("", "ad-b")) {
            SwipePlan plan = plan();
            check(plan, WAIT, 100);
            plan.finished(plan.sent(check(plan, WAIT, 4600).attempt()), 4800);
            expect(check(plan, new Page.Read(Page.Kind.READY, identity, ""), 10300).attempt(), 0);
        }
        SwipePlan captured = plan();
        check(captured, WAIT, 100);
        captured.finished(captured.sent(check(captured, WAIT, 4600).attempt()), 4800);
        expect(check(captured, new Page.Read(Page.Kind.READY, "", ""), 5150).nextCheck(), 10300L);
        expect(check(captured, READY, 10300).attempt(), 2);

        SwipePlan plan = plan();
        Page.Read noIdentity = new Page.Read(Page.Kind.WAIT, "", "");
        check(plan, noIdentity, 100);
        plan.finished(plan.sent(check(plan, noIdentity, 4600).attempt()), 4800);
        expect(check(plan, READY, 10300).attempt(), 0);
    }

    private void parametersApplyToNextAd() {
        SwipePlan plan = plan();
        check(plan, WAIT, 100);
        SwipePlan.Timing adjusted = new SwipePlan.Timing(1234, 2345, true);
        expect(plan.observe(WAIT, true, adjusted, 500).nextCheck(), 4600L);
        plan.finished(plan.sent(plan.observe(WAIT, true, adjusted, 4600).attempt()), 4800);
        expect(plan.observe(WAIT, true, adjusted, 5150).nextCheck(), 10300L);
        check(plan, DRAMA, 5200);
        expect(plan.observe(WAIT, true, adjusted, 5300).nextCheck(), 6544L);
    }

    private void releaseVersions() {
        expect(ReleaseVersion.parse("v1.1.0").compareTo(ReleaseVersion.parse("1.1.0")), 0);
        expect(ReleaseVersion.parse("v1.10.0").compareTo(ReleaseVersion.parse("1.2.9")), 1);
        expect(ReleaseVersion.parse("v1.0.9").compareTo(ReleaseVersion.parse("1.1.0")), -1);
        for (String invalid : List.of("1.1", "v1.1.0-rc1", "v1.01.0", "v4294967296.0.0")) {
            try {
                ReleaseVersion.parse(invalid);
                throw new AssertionError("Accepted invalid version " + invalid);
            } catch (IllegalArgumentException expected) {
                // Invalid tags do not offer an update.
            }
        }
    }

    private void replay(Path fixture) throws Exception {
        try (BufferedReader in = Files.newBufferedReader(fixture)) {
            String[] header = in.readLine().split("\t");
            Page.Kind expected = Page.Kind.valueOf(header[0]);
            boolean landscape = header.length > 1 && "landscape".equals(header[1]);
            List<Page.Node> nodes = new ArrayList<>();
            for (String row; (row = in.readLine()) != null;) {
                String[] p = row.split("\t", -1);
                nodes.add(new Page.Node(Integer.parseInt(p[0]), Integer.parseInt(p[1]),
                        p.length > 7 ? Double.parseDouble(p[7]) : .5,
                        Double.parseDouble(p[2]), Page.normalize(p[3]), Page.normalize(p[4]),
                        Boolean.parseBoolean(p[5]), Boolean.parseBoolean(p[6])));
            }
            Page.Read result = Page.classify(nodes, true, 1, landscape);
            if (result.kind() != expected) throw new AssertionError(fixture + ": " + result);
            if (result.ad() && !landscape) expect(result.identity().isEmpty(), false);
            System.out.println("通过公开节点样本 " + fixture.getFileName() + " · " + expected);
        }
    }

    private SwipePlan plan() { log.clear(); return new SwipePlan(log::add, () -> 10); }

    private static SwipePlan.Decision check(SwipePlan plan, Page.Read read, long now) {
        return plan.observe(read, true, DEFAULT, now);
    }

    private static Page.Node node(int card, int branch, double y, String text, String desc) {
        return new Page.Node(card, branch, .5, y, Page.normalize(text), Page.normalize(desc), true, branch == 2);
    }

    private static Page.Read read(Page.Node... nodes) {
        return Page.classify(List.of(nodes), true, 1, false);
    }

    private static void expect(Object actual, Object expected) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
