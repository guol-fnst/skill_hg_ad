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
    private static final String[] READY_TARGETS = {"上滑继续观看剧集", "上滑继续观看剧", "上滑继续观看短剧"};
    static boolean ready(String raw) {
        String text = Page.normalize(raw);
        if (text.startsWith("广告")) text = text.substring(2);
        return READY.matcher(text).matches();
    }
    /**
     * Tolerant match for the ready prompt after OCR. The bundled recognizer often misreads
     * 续/看/滑 on the low-contrast hint capsule (e.g. 继绫观者剧集). The prompt is only read
     * from a crop that is already gated by the ad label and position, so we accept a short
     * string that still starts with 上滑 and ends with 剧集/剧 within two edits of the phrase.
     */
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
        text = normalizeConfusable(text);
        if (text.length() < 6 || text.length() > 10) return false;
        if (!text.startsWith("上滑")) return false;
        if (!text.endsWith("剧集") && !text.endsWith("剧")) return false;
        int best = Integer.MAX_VALUE;
        for (String target : READY_TARGETS) best = Math.min(best, distance(text, target));
        return best <= 2;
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
    private static int distance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }
}
