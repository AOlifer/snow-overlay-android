package ru.sugroby.p0;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Fail-closed handles for one observed HOME layout, independent of Android node lifetimes. */
public final class WidgetCalibrationBindings {
    private static final AtomicLong NEXT_INSTANCE = new AtomicLong();
    private static final int MAX_CANDIDATES = 120;
    private static final int MAX_TARGETS = 64;
    private final long instance = NEXT_INSTANCE.incrementAndGet();
    private long epoch;
    private String context = "", fingerprint = "";
    private Lease lease = new Lease();
    private List<Target> targets = Collections.emptyList();

    private static final class Lease { volatile boolean active = true; }

    public static final class Target {
        public final String key;
        public final int index;
        public final Geometry.Bounds bounds;
        public final boolean persistent, hasIdentity;
        private final Lease lease;

        private Target(String key, int index, Geometry.Bounds bounds, boolean persistent,
                boolean hasIdentity, Lease lease) {
            this.key = key;
            this.index = index;
            this.bounds = bounds;
            this.persistent = persistent;
            this.hasIdentity = hasIdentity;
            this.lease = lease;
        }

        /** A UI editor must retain this handle and reject save after its lease expires. */
        public boolean isActive() { return lease.active; }
    }

    public synchronized void invalidate() {
        lease.active = false;
        lease = new Lease();
        epoch++;
        context = "";
        fingerprint = "";
        targets = Collections.emptyList();
    }

    /** Generic P0 does not consider a producer-assigned uniqueId a proven durable identity. */
    public List<Target> reconcile(String contextKey, List<LauncherHeuristics.Candidate> candidates) {
        return reconcile(contextKey, candidates, false);
    }

    public synchronized List<Target> reconcile(String contextKey,
            List<LauncherHeuristics.Candidate> candidates, boolean trustedWidgetIds) {
        if (contextKey == null || contextKey.isEmpty() || contextKey.length() > 4096
                || candidates == null || candidates.size() > MAX_CANDIDATES) {
            invalidate();
            return targets;
        }
        String scope = hash(contextKey);
        StringBuilder shape = new StringBuilder(trustedWidgetIds ? "trusted" : "temporary");
        Map<String, Integer> identities = new HashMap<>();
        for (LauncherHeuristics.Candidate candidate : candidates) {
            if (candidate == null || candidate.bounds == null || !candidate.bounds.valid()) {
                invalidate();
                return targets;
            }
            shape.append('|').append(boundsKey(candidate.bounds)).append(':')
                    .append(candidate.widget).append(':').append(candidate.dock).append(':')
                    .append(candidate.identityHash).append(':').append(candidate.structuralId)
                    .append(':').append(candidate.className);
            if (candidate.widget && !candidate.identityHash.isEmpty()) {
                identities.put(candidate.identityHash,
                        identities.getOrDefault(candidate.identityHash, 0) + 1);
            }
        }
        String nextFingerprint = hash(shape.toString());
        if (scope.equals(context) && nextFingerprint.equals(fingerprint)) return targets;
        invalidate();
        context = scope;
        fingerprint = nextFingerprint;
        List<Target> result = new ArrayList<>();
        for (int i = 0; i < candidates.size() && result.size() < MAX_TARGETS; i++) {
            LauncherHeuristics.Candidate candidate = candidates.get(i);
            if (!candidate.widget) continue;
            boolean identified = !candidate.identityHash.isEmpty();
            boolean persistent = trustedWidgetIds && identified
                    && identities.getOrDefault(candidate.identityHash, 0) == 1;
            String key = persistent
                    ? "p:" + hash("widget-v1|" + scope + "|" + candidate.identityHash
                            + "|" + boundsKey(candidate.bounds) + "|" + candidate.structuralId
                            + "|" + candidate.className)
                    : "t:" + instance + ":" + epoch + ":" + i;
            result.add(new Target(key, i + 1, candidate.bounds, persistent, identified, lease));
        }
        targets = Collections.unmodifiableList(result);
        return targets;
    }

    private static String boundsKey(Geometry.Bounds bounds) {
        return bounds.left + "," + bounds.top + "," + bounds.right + "," + bounds.bottom;
    }

    /** Hash opaque widget IDs before putting them in a Node; do not retain raw uniqueId strings. */
    public static String hashIdentity(String identity) {
        return identity == null || identity.isEmpty() || identity.length() > 2048
                ? "" : hash(identity);
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte item : digest) {
                int unsigned = item & 0xff;
                result.append(Character.forDigit(unsigned >>> 4, 16));
                result.append(Character.forDigit(unsigned & 15, 16));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
