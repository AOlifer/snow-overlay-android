package ru.sugroby.p0;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Manual, explicit updates from the repository's public P0 prerelease channel. */
public final class UpdateManager implements AutoCloseable {
    public interface Listener {
        void onStatus(String message);
        void onAvailable(Release release);
        void onUpToDate();
        void onDownloaded(Release release);
        void onError(String message);
    }

    public static final class Release {
        public final long versionCode;
        public final String versionName;
        public final String apkName;
        public final String sha256;
        public final long size;
        public final String sourceSha;
        public final String downloadUrl;
        private final String tag;

        private Release(JSONObject info, String tag, String downloadUrl, String applicationId)
                throws JSONException, IOException {
            this.tag = tag;
            versionCode = info.getLong("versionCode");
            if (info.getInt("schemaVersion") != 1 || versionCode != UpdatePolicy.versionFromTag(tag)
                    || info.getLong("runNumber") != versionCode
                    || !applicationId.equals(info.getString("applicationId"))) {
                throw new IOException("Описание P0-сборки не соответствует каналу приложения.");
            }
            versionName = info.getString("versionName");
            if (!versionName.equals("0.1-p0." + versionCode)) {
                throw new IOException("Неверная версия в описании P0-сборки.");
            }
            apkName = info.getString("apkName");
            if (!apkName.endsWith("-debug.apk")) throw new IOException("Файл не является P0 debug APK.");
            sha256 = UpdatePolicy.requireHash(info.getString("sha256"));
            size = info.getLong("size");
            if (size <= 0 || size > UpdatePolicy.MAX_APK_BYTES) {
                throw new IOException("Недопустимый размер P0-сборки.");
            }
            sourceSha = info.getString("sourceSha");
            if (!sourceSha.matches("[a-fA-F0-9]{40}")) throw new IOException("Неверный идентификатор исходников.");
            UpdatePolicy.requireAssetUrl(tag, apkName, downloadUrl);
            this.downloadUrl = downloadUrl;
        }

        public String label() {
            return versionName + " · " + Math.max(1L, size / 1024) + " КБ";
        }

        private JSONObject toJson(String applicationId) throws JSONException {
            return new JSONObject().put("schemaVersion", 1).put("applicationId", applicationId)
                    .put("versionCode", versionCode).put("runNumber", versionCode)
                    .put("versionName", versionName).put("apkName", apkName)
                    .put("sha256", sha256).put("size", size).put("sourceSha", sourceSha)
                    .put("tag", tag).put("downloadUrl", downloadUrl);
        }
    }

    private interface Event { void deliver(Listener listener); }
    private interface Work { void run() throws Exception; }
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private volatile Listener listener;
    private volatile boolean closed;
    private volatile Release pendingRelease;

    public UpdateManager(Context context) {
        this.context = context.getApplicationContext();
        restorePending();
    }

    public void setListener(Listener listener) { this.listener = listener; }
    public void clearListener() { listener = null; }
    public boolean isBusy() { return busy.get(); }
    public boolean hasDownloadedUpdate() {
        return pendingRelease != null && readyApk().isFile();
    }

    /** A check sends no diagnostic data. Network use begins only from this explicit call. */
    public void check() {
        submit("Проверяем P0-сборки на GitHub…", () -> {
            Release release = findUpdate();
            if (release == null) finish(Listener::onUpToDate);
            else finish(l -> l.onAvailable(release));
        });
    }

    /** Call only after the user has accepted the offered release. */
    public void download(Release release) {
        if (release == null) return;
        submit("Скачиваем и проверяем APK…", () -> {
            clearPending();
            File directory = updateDirectory();
            if (!directory.isDirectory() && !directory.mkdirs()) {
                throw new IOException("Не удалось создать закрытый каталог обновления.");
            }
            File temporary = new File(directory, "download.part");
            try {
                try (OutputStream out = new FileOutputStream(temporary)) {
                    long bytes = transfer(new URL(release.downloadUrl), out,
                            release.size, 180_000L);
                    if (bytes != release.size) throw new IOException("APK скачан не полностью.");
                }
                validateApk(temporary, release);
                Files.move(temporary.toPath(), readyApk().toPath(), StandardCopyOption.REPLACE_EXISTING);
                try (OutputStream out = new FileOutputStream(metadataFile())) {
                    out.write(release.toJson(context.getPackageName()).toString().getBytes(StandardCharsets.UTF_8));
                }
                pendingRelease = release;
                finish(l -> l.onDownloaded(release));
            } catch (Exception error) {
                clearPending();
                throw error;
            } finally {
                // No partial download is ever exposed by ApkFileProvider.
                if (temporary.exists()) temporary.delete();
            }
        });
    }

    /** Returns true when verification/installation was scheduled, false for a permission screen. */
    public boolean install(Activity activity) {
        Release release = pendingRelease;
        if (release == null || !readyApk().isFile()) {
            post(l -> l.onError("Сначала скачайте обновление заново."));
            return false;
        }
        if (busy.get() || closed) return false;
        if (!context.getPackageManager().canRequestPackageInstalls()) {
            try {
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + context.getPackageName())));
                post(l -> l.onStatus("Разрешите установку из «Сугробы P0», вернитесь и нажмите «Установить скачанное»."));
            } catch (ActivityNotFoundException | SecurityException error) {
                post(l -> l.onError("Откройте настройки Android и разрешите установку приложений из этого источника."));
            }
            return false;
        }
        WeakReference<Activity> target = new WeakReference<>(activity);
        submit("Повторно проверяем APK перед установкой…", () -> {
            try {
                validateApk(readyApk(), release);
            } catch (Exception error) {
                clearPending();
                throw error;
            }
            main.post(() -> {
                busy.set(false);
                Activity alive = target.get();
                if (closed || alive == null || alive.isFinishing() || alive.isDestroyed()) return;
                Uri uri = Uri.parse("content://" + context.getPackageName() + ".updates/update.apk");
                Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, ApkFileProvider.MIME_TYPE)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri("P0 update", uri));
                try {
                    alive.startActivity(intent);
                    post(l -> l.onStatus("Подтвердите обновление в системном установщике Android."));
                } catch (ActivityNotFoundException | SecurityException error) {
                    post(l -> l.onError("Android не открыл установщик APK. Проверьте разрешение установки из этого источника."));
                }
            });
        });
        return true;
    }

    private void submit(String status, Work task) {
        if (closed || !busy.compareAndSet(false, true)) return;
        post(l -> l.onStatus(status));
        worker.execute(() -> {
            try { task.run(); }
            catch (Exception error) {
                String message = error instanceof IOException ? error.getMessage()
                        : "Не удалось проверить обновление. Попробуйте позже.";
                if (message == null || message.length() > 250) message = "Не удалось проверить обновление.";
                final String safeMessage = message;
                finish(l -> l.onError(safeMessage));
            } finally { busy.set(false); }
        });
    }

    private void post(Event event) {
        main.post(() -> {
            Listener current = listener;
            if (!closed && current != null) event.deliver(current);
        });
    }

    private void finish(Event event) {
        main.post(() -> {
            busy.set(false);
            Listener current = listener;
            if (!closed && current != null) event.deliver(current);
        });
    }

    private Release findUpdate() throws Exception {
        String endpoint = "https://api.github.com/repos/" + UpdatePolicy.REPOSITORY + "/releases?per_page=20";
        JSONArray releases = new JSONArray(fetchText(new URL(endpoint), 2 * 1024 * 1024));
        long installed = installedVersion();
        List<JSONObject> eligible = new ArrayList<>();
        for (int i = 0; i < releases.length(); i++) {
            JSONObject item = releases.getJSONObject(i);
            String tag = item.optString("tag_name");
            if (item.optBoolean("draft", true) || !item.optBoolean("prerelease", false)
                    || !tag.matches("p0-[1-9][0-9]{0,9}")) continue;
            long version = UpdatePolicy.versionFromTag(tag);
            if (version > installed) eligible.add(item);
        }
        eligible.sort(Comparator.comparingLong((JSONObject item) ->
                Long.parseLong(item.optString("tag_name").substring(3))).reversed());
        // The channel is defined by the largest versionCode, never by mutable release timestamps.
        for (JSONObject item : eligible) {
            String tag = item.getString("tag_name");
            JSONArray assets = item.getJSONArray("assets");
            JSONObject metadata = assetNamed(assets, "build-info.json");
            if (metadata == null) continue; // A publishing run may still be uploading its assets.
            String metadataUrl = metadata.getString("browser_download_url");
            UpdatePolicy.requireAssetUrl(tag, "build-info.json", metadataUrl);
            JSONObject info = new JSONObject(fetchText(new URL(metadataUrl), 64 * 1024));
            JSONObject apk = assetNamed(assets, info.getString("apkName"));
            if (apk == null) continue;
            Release release = new Release(info, tag, apk.getString("browser_download_url"), context.getPackageName());
            if (release.size != apk.getLong("size")) throw new IOException("Размер APK не совпадает с описанием сборки.");
            return release;
        }
        return null;
    }

    private static JSONObject assetNamed(JSONArray assets, String name) throws JSONException {
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (name.equals(asset.optString("name")) && "uploaded".equals(asset.optString("state"))) return asset;
        }
        return null;
    }

    private static String fetchText(URL url, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        transfer(url, out, maxBytes, 45_000L);
        return out.toString(StandardCharsets.UTF_8.name());
    }

    private static long transfer(URL initial, OutputStream output, long limit, long timeLimit)
            throws IOException {
        URL url = initial;
        long deadline = SystemClock.elapsedRealtime() + timeLimit;
        for (int redirects = 0; redirects <= 5; redirects++) {
            UpdatePolicy.requireTrustedHttps(url);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(20_000);
            connection.setRequestProperty("User-Agent", "Sugroby-P0-updater");
            connection.setRequestProperty("Accept", "api.github.com".equalsIgnoreCase(url.getHost())
                    ? "application/vnd.github+json" : "application/octet-stream");
            if ("api.github.com".equalsIgnoreCase(url.getHost())) {
                connection.setRequestProperty("X-GitHub-Api-Version", "2026-03-10");
            }
            try {
                if (Thread.currentThread().isInterrupted() || SystemClock.elapsedRealtime() > deadline) {
                    throw new IOException("Проверка обновления прервана или заняла слишком много времени.");
                }
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("GitHub вернул пустой адрес перенаправления.");
                    url = new URL(url, location);
                    continue;
                }
                if (status != 200) {
                    if (status == 403 || status == 429) throw new IOException("GitHub ограничил частоту запросов. Повторите проверку позже.");
                    if (status == 404) throw new IOException("P0-сборка пока недоступна на GitHub.");
                    throw new IOException("GitHub не выдал файл обновления (HTTP " + status + ").");
                }
                long declared = connection.getContentLengthLong();
                if (declared > limit) throw new IOException("Файл обновления превышает разрешённый размер.");
                long count = 0;
                try (InputStream input = connection.getInputStream()) {
                    byte[] buffer = new byte[32 * 1024];
                    int amount;
                    while ((amount = input.read(buffer)) != -1) {
                        if (Thread.currentThread().isInterrupted() || SystemClock.elapsedRealtime() > deadline) {
                            throw new IOException("Скачивание прервано или заняло слишком много времени.");
                        }
                        count += amount;
                        if (count > limit) throw new IOException("Файл обновления превышает разрешённый размер.");
                        output.write(buffer, 0, amount);
                    }
                }
                return count;
            } finally { connection.disconnect(); }
        }
        throw new IOException("GitHub вернул слишком много перенаправлений.");
    }

    private void validateApk(File file, Release release) throws Exception {
        if (!file.isFile() || file.length() != release.size) throw new IOException("Размер скачанного APK изменился.");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[32 * 1024];
            int amount;
            while ((amount = input.read(buffer)) != -1) digest.update(buffer, 0, amount);
        }
        if (!release.sha256.equals(UpdatePolicy.hex(digest.digest()))) {
            throw new IOException("SHA-256 скачанного APK не совпадает с опубликованной.");
        }
        PackageManager manager = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        @SuppressWarnings("deprecation")
        PackageInfo archive = manager.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        @SuppressWarnings("deprecation")
        PackageInfo current = manager.getPackageInfo(context.getPackageName(), flags);
        if (archive == null || !context.getPackageName().equals(archive.packageName)
                || version(archive) != release.versionCode || version(archive) <= version(current)
                || !release.versionName.equals(archive.versionName)) {
            throw new IOException("APK не соответствует этому приложению или не является новой версией.");
        }
        if (archive.applicationInfo == null || archive.applicationInfo.minSdkVersion > Build.VERSION.SDK_INT) {
            throw new IOException("Для этой сборки нужна более новая версия Android.");
        }
        Set<String> expected = signerHashes(current);
        if (expected.isEmpty() || !expected.equals(signerHashes(archive))) {
            throw new IOException("Подпись APK отличается от установленного приложения. Обновление отменено.");
        }
    }

    @SuppressWarnings("deprecation")
    private static Set<String> signerHashes(PackageInfo info) throws NoSuchAlgorithmException {
        Signature[] signatures;
        if (Build.VERSION.SDK_INT >= 28) {
            if (info.signingInfo == null) return new HashSet<>();
            if (info.signingInfo.hasMultipleSigners()) signatures = info.signingInfo.getApkContentsSigners();
            else {
                Signature[] history = info.signingInfo.getSigningCertificateHistory();
                signatures = history == null || history.length == 0 ? null
                        : new Signature[]{history[history.length - 1]};
            }
        } else signatures = info.signatures;
        Set<String> hashes = new HashSet<>();
        if (signatures != null) {
            for (Signature signature : signatures) {
                hashes.add(UpdatePolicy.hex(MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())));
            }
        }
        return hashes;
    }

    @SuppressWarnings("deprecation")
    private long installedVersion() throws PackageManager.NameNotFoundException {
        return version(context.getPackageManager().getPackageInfo(context.getPackageName(), 0));
    }

    @SuppressWarnings("deprecation")
    private static long version(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private File updateDirectory() { return new File(context.getCacheDir(), "p0-update"); }
    private File readyApk() { return new File(updateDirectory(), "update.apk"); }
    private File metadataFile() { return new File(updateDirectory(), "build-info.json"); }

    private void restorePending() {
        File metadata = metadataFile();
        if (!readyApk().isFile() || !metadata.isFile()) return;
        try {
            if (metadata.length() > 64 * 1024) throw new IOException("Metadata too large");
            JSONObject info = new JSONObject(new String(Files.readAllBytes(metadata.toPath()), StandardCharsets.UTF_8));
            Release candidate = new Release(info, info.getString("tag"), info.getString("downloadUrl"), context.getPackageName());
            if (candidate.versionCode <= installedVersion()) clearPending();
            else pendingRelease = candidate; // Hash and certificate are rechecked off the UI thread before install.
        } catch (Exception error) { clearPending(); }
    }

    private void clearPending() {
        pendingRelease = null;
        readyApk().delete();
        metadataFile().delete();
    }

    @Override public void close() {
        closed = true;
        listener = null;
        worker.shutdownNow();
    }
}
