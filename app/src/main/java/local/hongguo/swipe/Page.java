package local.hongguo.swipe;

import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

final class Page {
    static final String HONGGUO = "com.phoenix.read";
    static final String MEDIA_CONTAINER = HONGGUO + ":id/container";
    private static final Pattern SPACE = Pattern.compile("[\\p{Z}\\s\\u200B\\uFEFF]+");
    private static final Pattern READY = Pattern.compile("上滑继续观看?短剧[。！!]?");
    private static final Pattern LAND_READY = Pattern.compile("上滑继续观看?剧集[。！!]?");
    private static final Pattern WAIT = Pattern.compile("[0-9０-９]+秒后可继续上滑观看?(?:短剧|剧)[。！!]?");
    private static final Pattern EPISODE = Pattern.compile("第[0-9０-９]+集");

    enum Kind { READY, WAIT, DRAMA, UNKNOWN, OUTSIDE }

    record Node(int card, int branch, double x, double y, String text, String desc, boolean leaf, boolean inMedia) {}
    record Read(Kind kind, String identity, String detail) {
        static Read outside(String detail) { return new Read(Kind.OUTSIDE, "", detail); }
        static Read unknown(String detail) { return new Read(Kind.UNKNOWN, "", detail); }
        boolean ad() { return kind == Kind.READY || kind == Kind.WAIT; }
    }

    static String normalize(CharSequence value) {
        return value == null ? "" : SPACE.matcher(value).replaceAll("");
    }

    static Read classify(List<Node> nodes, boolean complete, int windowId, boolean landscape) {
        if (!complete) return Read.unknown("节点树读取不完整");

        Node marker = null;
        Node prompt = null;
        Kind hint = null;
        boolean episodes = false;
        boolean speed = false;
        boolean episode = false;
        boolean adLabelFound = false;
        boolean hintFound = false;
        boolean swipeTextFound = false;
        for (Node node : nodes) {
            if (adLabel(node)) {
                adLabelFound = true;
                if (node.card >= 0 && node.inMedia && node.y <= .30) {
                    if (marker != null) return Read.unknown("出现多个广告标记");
                    marker = node;
                }
            }
            Kind candidate = hint(node.text);
            if (candidate == null) candidate = hint(node.desc);
            if (candidate == null && landscape
                    && (landReady(node.text) || landReady(node.desc))) {
                candidate = Kind.READY;
            }
            swipeTextFound |= candidate != null || node.text.contains("上滑") || node.desc.contains("上滑");
            if (candidate != null) {
                hintFound = true;
                if (node.card >= 0 && (node.y >= .85 || (landscape && candidate == Kind.READY
                        && node.x >= .55 && node.y <= .30))) {
                    if (prompt != null) return Read.unknown("出现多个滑动提示");
                    prompt = node;
                    hint = candidate;
                }
            }
            episodes |= node.y >= .75 && "选集".equals(node.text);
            speed |= node.y <= .30 && "倍速".equals(node.text);
            episode |= node.y <= .30 && node.text.startsWith("第") && EPISODE.matcher(node.text).matches();
        }

        if (marker != null && prompt != null) {
            if (marker.card != prompt.card) return Read.unknown("广告标记和滑动提示分属不同卡片");
            if (speed) return Read.unknown("广告标记与正剧倍速控件同时可见");
            if (prompt.y < .85) {
                double gap = marker.x - prompt.x;
                if (marker.x >= .65 && gap >= .03 && gap <= .35 && Math.abs(marker.y - prompt.y) <= .12) {
                    return new Read(Kind.READY, "", "横屏右上角广告标记与直接上滑提示同卡片");
                }
                return Read.unknown("横屏上滑提示与广告标记位置不一致");
            }
            TreeSet<String> creative = new TreeSet<>();
            for (Node node : nodes) {
                if (node.card == marker.card && node.branch == marker.branch && node.inMedia && node.leaf
                        && node.y >= .74 && node.y <= .88 && !node.desc.isEmpty()
                        && !adLabel(node) && hint(node.desc) == null) {
                    creative.add(node.desc);
                }
            }
            String identity = "";
            if (creative.size() >= 2) {
                StringBuilder key = new StringBuilder().append(windowId);
                for (String part : creative) key.append('\n').append(part);
                identity = key.toString();
            }
            return new Read(hint, identity, "广告标记与底部提示同卡片，素材标识"
                    + (identity.isEmpty() ? "不足" : "可读"));
        }
        if (!adLabelFound && !hintFound && episodes && (speed || episode)) {
            return new Read(Kind.DRAMA, "", "已确认正剧控件");
        }
        String ad = marker != null ? "已匹配" : adLabelFound ? "已读到，位置或层级不符" : "未读到";
        String swipe = prompt != null ? hintName(hint)
                : hintFound ? "已读到，位置或层级不符" : swipeTextFound ? "有上滑文字，文案不匹配" : "未读到";
        return Read.unknown((landscape ? "横屏" : "竖屏") + "广告标记：" + ad + "，滑动提示：" + swipe);
    }

    private static boolean adLabel(Node node) {
        return "广告".equals(node.text) || "广告".equals(node.desc);
    }

    private static Kind hint(String value) {
        if (!value.contains("上滑")) return null;
        if (READY.matcher(value).matches()) return Kind.READY;
        if (WAIT.matcher(value).matches()) return Kind.WAIT;
        return null;
    }

    private static boolean landReady(String value) {
        return value.contains("上滑") && LAND_READY.matcher(value).matches();
    }

    static String hintName(Kind kind) {
        return kind == Kind.READY ? "直接可滑" : "等待后可滑";
    }
}
