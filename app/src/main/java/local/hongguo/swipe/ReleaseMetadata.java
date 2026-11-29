package local.hongguo.swipe;

import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URI;

final class ReleaseMetadata {
    static final int MAX_APK_BYTES = 128 * 1024 * 1024;
    record Asset(String version, String url, int size, String digest) {}

    static Asset parse(String json, String current, String filename) throws Exception {
        JSONObject release = new JSONObject(json);
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) {
            throw new IllegalArgumentException("发布版本尚未正式发布");
        }
        String version = release.getString("tag_name");
        if (ReleaseVersion.parse(version).compareTo(ReleaseVersion.parse(current)) <= 0) return null;
        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (!filename.equals(asset.optString("name")) || !"uploaded".equals(asset.optString("state"))) continue;
            int size = asset.getInt("size");
            String digest = asset.optString("digest");
            URI url = new URI(asset.getString("browser_download_url"));
            String path = "/guol-fnst/skill_hg_ad/releases/download/" + version + "/" + filename;
            if (size <= 0 || size > MAX_APK_BYTES || !digest.matches("sha256:[a-fA-F0-9]{64}")
                    || !"https".equals(url.getScheme()) || !"github.com".equals(url.getHost())
                    || url.getUserInfo() != null || (url.getPort() != -1 && url.getPort() != 443)
                    || url.getQuery() != null || url.getFragment() != null || !path.equals(url.getRawPath())) {
                throw new IllegalArgumentException("发布包的大小、下载地址或校验值无效");
            }
            return new Asset(version, url.toString(), size, digest.substring(7));
        }
        throw new IllegalArgumentException("最新版尚未上传对应 APK");
    }
}
