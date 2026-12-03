package ru.sugroby.p0;

import java.io.IOException;
import java.net.URL;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Small Android-independent validation rules for the diagnostic update channel. */
final class UpdatePolicy {
    static final String REPOSITORY = "AOlifer/snow-overlay-android";
    static final long MAX_APK_BYTES = 50L * 1024 * 1024;
    static final Set<String> HOSTS = new HashSet<>(Arrays.asList(
            "api.github.com", "github.com", "release-assets.githubusercontent.com",
            "objects.githubusercontent.com"));

    private UpdatePolicy() { }

    static void requireTrustedHttps(URL url) throws IOException {
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null
                || (url.getPort() != -1 && url.getPort() != 443)
                || !HOSTS.contains(url.getHost().toLowerCase(Locale.ROOT))) {
            throw new IOException("Адрес обновления не относится к разрешённым HTTPS-адресам GitHub.");
        }
    }

    static long versionFromTag(String tag) throws IOException {
        if (tag == null || !tag.matches("p0-[1-9][0-9]{0,9}")) {
            throw new IOException("Неверный тег P0-сборки.");
        }
        long value = Long.parseLong(tag.substring(3));
        if (value > 2_100_000_000L) throw new IOException("Неверный номер P0-сборки.");
        return value;
    }

    static void requireAssetUrl(String tag, String filename, String address) throws IOException {
        versionFromTag(tag);
        if (filename == null || !filename.matches("[A-Za-z0-9._-]{1,140}")) {
            throw new IOException("Неверное имя файла обновления.");
        }
        URL url = new URL(address);
        requireTrustedHttps(url);
        String path = "/" + REPOSITORY + "/releases/download/" + tag + "/" + filename;
        if (!"github.com".equalsIgnoreCase(url.getHost()) || !path.equals(url.getPath())
                || url.getQuery() != null || url.getRef() != null) {
            throw new IOException("Файл обновления находится вне репозитория приложения.");
        }
    }

    static String requireHash(String hash) throws IOException {
        if (hash == null || !hash.matches("[a-fA-F0-9]{64}")) {
            throw new IOException("В описании сборки отсутствует корректная SHA-256.");
        }
        return hash.toLowerCase(Locale.ROOT);
    }

    static String hex(byte[] bytes) {
        char[] result = new char[bytes.length * 2];
        char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) {
            result[i * 2] = digits[(bytes[i] >>> 4) & 15];
            result[i * 2 + 1] = digits[bytes[i] & 15];
        }
        return new String(result);
    }
}
