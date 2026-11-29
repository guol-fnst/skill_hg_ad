package local.hongguo.swipe;

import java.util.regex.Pattern;
import java.util.regex.Matcher;

final class OcrText {
    // The up-arrow and ad dropdown in actual captures can be OCR'd as 公/会 and v.
    // Only allow those decorations around the full, exact ready phrase; no fuzzy text match.
    private static final Pattern READY = Pattern.compile("[↑⇧公会]?上滑继续观看?剧集[。！!]?(?:广告)?[vV∨⌄]?");
    private static final Pattern WAIT = Pattern.compile("^([0-9０-９]{1,3})(?:秒|[sS])后");
    static boolean ready(String raw) {
        String text = Page.normalize(raw);
        if (text.startsWith("广告")) text = text.substring(2);
        return READY.matcher(text).matches();
    }
    static int seconds(String raw) {
        String text = Page.normalize(raw);
        if (!text.contains("上滑") && !text.contains("观看")) return 0;
        Matcher match = WAIT.matcher(text);
        if (!match.find()) return 0;
        int value = 0;
        for (char digit : match.group(1).toCharArray()) value = value * 10 + Character.digit(digit, 10);
        return value;
    }
    static boolean waitingShape(String raw) {
        String text = Page.normalize(raw);
        return WAIT.matcher(text).find() || text.contains("继续上滑") || text.contains("上滑观看")
                || (text.contains("后") && (text.contains("滑") || text.contains("观看")));
    }
}
