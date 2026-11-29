package local.hongguo.swipe;

import java.util.regex.Pattern;

final class OcrText {
    // The up-arrow and ad dropdown in actual captures can be OCR'd as 公/会 and v.
    // Only allow those decorations around the full, exact ready phrase; no fuzzy text match.
    private static final Pattern READY = Pattern.compile("[↑⇧公会]?上滑继续观看?剧集[。！!]?(?:广告)?[vV∨⌄]?");
    static boolean ready(String raw) {
        String text = Page.normalize(raw);
        if (text.startsWith("广告")) text = text.substring(2);
        return READY.matcher(text).matches();
    }
}
