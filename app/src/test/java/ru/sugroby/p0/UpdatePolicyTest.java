package ru.sugroby.p0;

import org.junit.Test;

import java.io.IOException;
import java.net.URL;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public final class UpdatePolicyTest {
    @Test public void acceptsOnlyPinnedPublicRepositoryAssets() throws Exception {
        UpdatePolicy.requireAssetUrl("p0-12", "Sugroby-P0-12-deadbee-debug.apk",
                "https://github.com/AOlifer/snow-overlay-android/releases/download/p0-12/Sugroby-P0-12-deadbee-debug.apk");
        UpdatePolicy.requireTrustedHttps(new URL("https://release-assets.githubusercontent.com/asset?signature=temporary"));
        rejects(() -> UpdatePolicy.requireAssetUrl("p0-12", "build-info.json",
                "https://github.com/someone/another-repo/releases/download/p0-12/build-info.json"));
        rejects(() -> UpdatePolicy.requireAssetUrl("p0-12", "build-info.json",
                "https://github.com/AOlifer/snow-overlay-android/releases/download/p0-11/build-info.json"));
    }

    @Test public void rejectsUnsafeRedirectDestinations() throws Exception {
        for (String url : new String[]{"http://github.com/release", "https://github.com.evil.example/release",
                "https://127.0.0.1/asset", "https://github.com:444/asset", "https://user:password@github.com/asset",
                "file:///private/update.apk"}) {
            rejects(() -> UpdatePolicy.requireTrustedHttps(new URL(url)));
        }
    }

    @Test public void rejectsTraversalAndMetadataQueryStrings() throws Exception {
        rejects(() -> UpdatePolicy.requireAssetUrl("p0-1", "../build-info.json",
                "https://github.com/AOlifer/snow-overlay-android/releases/download/p0-1/../build-info.json"));
        rejects(() -> UpdatePolicy.requireAssetUrl("p0-1", "build-info.json",
                "https://github.com/AOlifer/snow-overlay-android/releases/download/p0-1/build-info.json?other=repo"));
        rejects(() -> UpdatePolicy.requireAssetUrl("p0-1", "build-info.json",
                "https://github.com/AOlifer/snow-overlay-android/releases/download/p0-1/build-info.json#ignored"));
    }

    @Test public void acceptsOnlyPositiveBoundedP0Versions() throws Exception {
        assertEquals(123, UpdatePolicy.versionFromTag("p0-123"));
        for (String tag : new String[]{"p0-0", "p0-01", "p0--1", "stable-1", "p0-2100000001", "p0-99999999999"}) {
            rejects(() -> UpdatePolicy.versionFromTag(tag));
        }
    }

    @Test public void validatesHashAndFormatsSignedBytes() throws Exception {
        String upper = "A".repeat(64);
        assertEquals("a".repeat(64), UpdatePolicy.requireHash(upper));
        assertEquals("007f80ff", UpdatePolicy.hex(new byte[]{0, 127, -128, -1}));
        rejects(() -> UpdatePolicy.requireHash("not-a-hash"));
        rejects(() -> UpdatePolicy.requireHash("g".repeat(64)));
    }

    private interface CheckedRunnable { void run() throws Exception; }
    private static void rejects(CheckedRunnable action) throws Exception {
        try { action.run(); fail("Unsafe update input was accepted"); }
        catch (IOException expected) { /* Validation must fail closed. */ }
    }
}
