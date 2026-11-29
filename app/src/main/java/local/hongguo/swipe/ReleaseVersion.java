package local.hongguo.swipe;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

record ReleaseVersion(int major, int minor, int patch) implements Comparable<ReleaseVersion> {
    private static final Pattern FORMAT = Pattern.compile("v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)");

    static ReleaseVersion parse(String value) {
        Matcher parts = FORMAT.matcher(value);
        if (!parts.matches()) throw new IllegalArgumentException("无效的版本号");
        return new ReleaseVersion(Integer.parseInt(parts.group(1)),
                Integer.parseInt(parts.group(2)), Integer.parseInt(parts.group(3)));
    }

    @Override public int compareTo(ReleaseVersion other) {
        int result = Integer.compare(major, other.major);
        if (result == 0) result = Integer.compare(minor, other.minor);
        return result != 0 ? result : Integer.compare(patch, other.patch);
    }
}
