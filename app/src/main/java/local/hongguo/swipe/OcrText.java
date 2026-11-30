package local.hongguo.swipe;

import java.util.regex.Pattern;
import java.util.regex.Matcher;

final class OcrText {
    // The up-arrow and ad dropdown in actual captures can be OCR'd as 公/会 and v.
    // Only allow those decorations around the full, exact ready phrase; no fuzzy text match.
    private static final Pattern READY = Pattern.compile("[↑⇧公会]?上滑继续观看?剧集[。！!]?(?:广告)?[vV∨⌄]?");
    private static final Pattern WAIT = Pattern.compile("^([0-9０-９]{1,3})(?:秒|[sS])后");
    private static final String LEAD_DECORATION = "↑⇧公会全参兰";
    private static final String TRAIL_DECORATION = "vV∨⌄";
    private static final Pattern NORMALIZED_READY = Pattern.compile("上滑继续观看?(?:剧集|短剧|剧)[。！!]?");
    static boolean ready(String raw) {
        String text = Page.normalize(raw);
        if (text.startsWith("广告")) text = text.substring(2);
        return READY.matcher(text).matches();
    }
    /** Match the complete prompt after correcting known OCR substitutions. */
    static boolean readyLoose(String raw) {
        String text = Page.normalize(raw);
        if (text.isEmpty()) return false;
        if (LEAD_DECORATION.indexOf(text.charAt(0)) >= 0) text = text.substring(1);
        if (text.startsWith("广告")) text = text.substring(2);
        for (boolean changed = true; changed;) {
            changed = false;
            if (text.endsWith("广告")) {
                text = text.substring(0, text.length() - 2);
                changed = true;
            }
            int end = text.length();
            while (end > 0 && TRAIL_DECORATION.indexOf(text.charAt(end - 1)) >= 0) end--;
            if (end != text.length()) {
                text = text.substring(0, end);
                changed = true;
            }
        }
        return NORMALIZED_READY.matcher(normalizeConfusable(text)).matches();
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
    // Common Chinese OCR substitutions seen on the compressed landscape hint text.
    private static String normalizeConfusable(String text) {
        StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            switch (value) {
                case '绫': case '績': case '绩': case '渎': case '讀': case '續': value = '续'; break;
                case '者': case '春': case '香': case '着': case '眷': value = '看'; break;
                case '澄': case '清': case '猾': value = '滑'; break;
                case '觏': case '観': value = '观'; break;
                default:
            }
            result.append(value);
        }
        return result.toString();
    }
}
