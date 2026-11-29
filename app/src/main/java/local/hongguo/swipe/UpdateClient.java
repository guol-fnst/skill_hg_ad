package local.hongguo.swipe;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

final class UpdateClient {
    static final String RELEASE_PAGE = "https://github.com/guol-fnst/skill_hg_ad/releases/latest";
    private static final String API = "https://api.github.com/repos/guol-fnst/skill_hg_ad/releases";
    private static final String APK = "experiment".equals(BuildConfig.FLAVOR)
            ? "hongguo-swipe-ocr-test.apk" : "hongguo-swipe.apk";
    static final String DOWNLOAD_PAGE = RELEASE_PAGE + "/download/" + APK;

    record Release(String version, String downloadUrl, int size, String digest) {}

    static final class UpdateException extends Exception {
        UpdateException(String message) { super(message); }
    }

    static PackageInfo installed(Context context, int flags) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), flags);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    static File pending(Context context) {
        return new File(context.getCacheDir(), "update-from-" + installed(context, 0).versionCode + ".apk");
    }

    static Release latest(String current) throws IOException, UpdateException {
        URL url = new URL(API + "/latest");
        try (InputStream input = open(url, "application/vnd.github+json")) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            transfer(input, body, 256 * 1024, null);
            try {
                ReleaseMetadata.Asset asset = ReleaseMetadata.parse(body.toString("UTF-8"), current, APK);
                return asset == null ? null : new Release(asset.version(), asset.url(), asset.size(), asset.digest());
            } catch (Exception e) { throw new UpdateException("GitHub 版本信息无效：" + e.getMessage()); }
        }
    }

    static void download(Context context, Release release) throws IOException, UpdateException {
        File cached = pending(context);
        File temp = File.createTempFile("hongguo-update-", ".apk", context.getCacheDir());
        try {
            MessageDigest digest = sha256();
            URL url = new URL(release.downloadUrl());
            try (InputStream input = open(url, "application/octet-stream");
                 OutputStream output = new FileOutputStream(temp)) {
                int size = transfer(input, output, release.size(), digest);
                if (size != release.size() || !hex(digest.digest()).equalsIgnoreCase(release.digest())) {
                    throw new UpdateException("APK 校验失败，请重新下载");
                }
            }
            verifyApk(context, temp, release.version());
            if (!temp.renameTo(cached)) throw new IOException("保存 APK 失败");
        } finally {
            if (temp.exists()) temp.delete();
        }
    }

    private static void verifyApk(Context context, File file, String tag) throws UpdateException {
        PackageManager pm = context.getPackageManager();
        PackageInfo existing = installed(context, PackageManager.GET_SIGNATURES);
        PackageInfo downloaded = pm.getPackageArchiveInfo(file.getAbsolutePath(), PackageManager.GET_SIGNATURES);
        if (downloaded == null || !existing.packageName.equals(downloaded.packageName)
                || downloaded.versionCode <= existing.versionCode
                || (!tag.equals("v" + downloaded.versionName) && !tag.equals(downloaded.versionName))
                || existing.signatures == null || !Arrays.equals(existing.signatures, downloaded.signatures)) {
            throw new UpdateException("APK 的包名、版本或签名与已安装应用不匹配");
        }
    }

    private static InputStream open(URL url, String accept) throws IOException, UpdateException {
        for (int redirects = 0; redirects <= 3; redirects++) {
            boolean api = "api.github.com".equals(url.getHost());
            if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null
                    || (url.getPort() != -1 && url.getPort() != 443)
                    || (!api && !"github.com".equals(url.getHost()) && !"release-assets.githubusercontent.com".equals(url.getHost())
                             && !"objects.githubusercontent.com".equals(url.getHost()))) {
                throw new UpdateException("GitHub 返回了不支持的下载地址");
            }
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(20_000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", accept);
            connection.setRequestProperty("User-Agent", "HongguoSwipe");
            if (api) {
                connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            }
            boolean handedOff = false;
            try {
                int status = connection.getResponseCode();
                if (status == 200) {
                    InputStream stream = connection.getInputStream();
                    handedOff = true;
                    return new FilterInputStream(stream) {
                        @Override public void close() throws IOException {
                            try { super.close(); } finally { connection.disconnect(); }
                        }
                    };
                }
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new UpdateException("GitHub 下载地址缺失");
                    url = new URL(url, location);
                    continue;
                }
                if (status == 403 || status == 429) throw new UpdateException("GitHub 请求受限，请稍后重试或使用浏览器下载");
                if (status == 404) throw new UpdateException("尚无可用的公开更新或下载文件");
                throw new UpdateException("GitHub 暂时无法提供更新（HTTP " + status + "）");
            } finally {
                if (!handedOff) connection.disconnect();
            }
        }
        throw new UpdateException("GitHub 下载重定向次数过多");
    }

    private static int transfer(InputStream input, OutputStream output, int limit, MessageDigest digest)
            throws IOException, UpdateException {
        byte[] buffer = new byte[8192];
        int total = 0;
        for (int count; (count = input.read(buffer)) != -1;) {
            total += count;
            if (total > limit) throw new UpdateException("下载内容超过预期大小");
            output.write(buffer, 0, count);
            if (digest != null) digest.update(buffer, 0, count);
        }
        return total;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) hex.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return hex.toString();
    }
}
