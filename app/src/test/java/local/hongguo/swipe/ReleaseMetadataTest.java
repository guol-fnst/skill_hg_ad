package local.hongguo.swipe;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ReleaseMetadataTest {
    private JSONObject release(String name) throws Exception {
        return new JSONObject().put("tag_name", "v1.1.4").put("assets", new JSONArray().put(
                new JSONObject().put("name", name).put("state", "uploaded").put("size", 47_000_000)
                        .put("digest", "sha256:" + "ab".repeat(32))
                        .put("browser_download_url", "https://github.com/guol-fnst/skill_hg_ad/releases/download/v1.1.4/" + name)));
    }
    @Test public void publicAssetsSupportBundledOcrAndSeparateChannels() throws Exception {
        for (String name : new String[]{"hongguo-swipe.apk", "hongguo-swipe-ocr-test.apk"}) {
            ReleaseMetadata.Asset asset = ReleaseMetadata.parse(release(name).toString(), "1.1.3", name);
            assertEquals(47_000_000, asset.size());
            assertEquals("ab".repeat(32), asset.digest());
            assertTrue(asset.url().endsWith(name));
        }
    }
    @Test public void currentVersionNeedsNoDownload() throws Exception {
        assertNull(ReleaseMetadata.parse(release("hongguo-swipe.apk").toString(), "1.1.4", "hongguo-swipe.apk"));
    }
    @Test public void wrongChannelAndUnpublishedAssetsFail() throws Exception {
        reject(release("hongguo-swipe-ocr-test.apk"));
        reject(release("hongguo-swipe.apk").put("prerelease", true));
        reject(release("hongguo-swipe.apk").put("draft", true));
        JSONObject pending = release("hongguo-swipe.apk");
        pending.getJSONArray("assets").getJSONObject(0).put("state", "new");
        reject(pending);
    }
    @Test public void tamperedSizeDigestAndUrlFail() throws Exception {
        for (Object[] change : new Object[][]{
                {"size", 0}, {"size", ReleaseMetadata.MAX_APK_BYTES + 1}, {"digest", ""},
                {"browser_download_url", "http://github.com/guol-fnst/skill_hg_ad/releases/download/v1.1.4/hongguo-swipe.apk"},
                {"browser_download_url", "https://github.com/attacker/other/releases/download/v1.1.4/hongguo-swipe.apk"},
                {"browser_download_url", "https://github.com.evil.example/guol-fnst/skill_hg_ad/releases/download/v1.1.4/hongguo-swipe.apk"},
                {"browser_download_url", "https://github.com/guol-fnst/skill_hg_ad/releases/download/v1.1.3/hongguo-swipe.apk"}}) {
            JSONObject value = release("hongguo-swipe.apk");
            value.getJSONArray("assets").getJSONObject(0).put((String) change[0], change[1]);
            reject(value);
        }
    }
    private void reject(JSONObject value) throws Exception {
        try { ReleaseMetadata.parse(value.toString(), "1.1.3", "hongguo-swipe.apk"); fail("Accepted invalid metadata"); }
        catch (IllegalArgumentException expected) { }
    }
}
