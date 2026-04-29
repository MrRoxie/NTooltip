package com.narva.ntooltip.util;

import com.narva.ntooltip.NTooltip;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks GitHub Releases for a newer version of NTooltip.
 *
 * <p>The check runs on an async Bukkit task so it never blocks the main thread.
 * Results are stored atomically and can be polled at any time after the check
 * completes via {@link #isCheckComplete()}.
 *
 * <h3>Configuration (config.yml)</h3>
 * <pre>
 * update-checker:
 *   enabled: true
 *   github-repo: "NarvaDevelopment/NTooltip"
 * </pre>
 */
public final class UpdateChecker {

    private static final String GITHUB_API    = "https://api.github.com/repos/%s/releases/latest";
    private static final Pattern TAG_PATTERN  = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern HTML_PATTERN = Pattern.compile("\"html_url\"\\s*:\\s*\"([^\"]+)\"");
    private static final int TIMEOUT_MS = 5_000;

    private final NTooltip plugin;

    private final AtomicBoolean updateAvailable = new AtomicBoolean(false);
    private final AtomicBoolean checkComplete   = new AtomicBoolean(false);
    private final AtomicReference<String> latestVersion = new AtomicReference<>(null);
    private final AtomicReference<String> downloadUrl   = new AtomicReference<>(null);

    public UpdateChecker(NTooltip plugin) {
        this.plugin = plugin;
    }

    // ── Public API ─────────────────────────────────────────────────────────

    /**
     * Starts an async update check. The console is notified automatically
     * when the check finishes. Safe to call multiple times — subsequent calls
     * while a check is already complete are effectively no-ops on the network.
     */
    public void checkAsync() {
        if (!plugin.getConfigManager().isUpdateCheckerEnabled()) {
            checkComplete.set(true);
            return;
        }

        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                String repo   = plugin.getConfigManager().getGithubRepo();
                String apiUrl = String.format(GITHUB_API, repo);

                HttpURLConnection conn = (HttpURLConnection) URI.create(apiUrl).toURL().openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "NTooltip-UpdateChecker/1.0");
                conn.setConnectTimeout(TIMEOUT_MS);
                conn.setReadTimeout(TIMEOUT_MS);

                int code = conn.getResponseCode();
                if (code != 200) {
                    plugin.debugLog("[UpdateChecker] GitHub API returned HTTP " + code);
                    checkComplete.set(true);
                    return;
                }

                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(conn.getInputStream()))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                conn.disconnect();

                String json = sb.toString();
                Matcher tagMatcher  = TAG_PATTERN.matcher(json);
                Matcher htmlMatcher = HTML_PATTERN.matcher(json);

                if (!tagMatcher.find()) {
                    plugin.debugLog("[UpdateChecker] Could not parse tag_name from GitHub response.");
                    checkComplete.set(true);
                    return;
                }

                String latest  = tagMatcher.group(1).replaceFirst("^[vV]", "");
                String current = plugin.getPluginMeta().getVersion();
                String url     = htmlMatcher.find()
                        ? htmlMatcher.group(1)
                        : "https://github.com/" + repo + "/releases/latest";

                latestVersion.set(latest);
                downloadUrl.set(url);

                if (isNewer(latest, current)) {
                    updateAvailable.set(true);
                }

                checkComplete.set(true);
                logResult(current, latest);

            } catch (Exception e) {
                plugin.debugLog("[UpdateChecker] Check failed: " + e.getMessage());
                checkComplete.set(true);
            }
        });
    }

    /** @return true if a newer version was found */
    public boolean isUpdateAvailable()  { return updateAvailable.get(); }

    /** @return true when the HTTP request has finished (success or failure) */
    public boolean isCheckComplete()    { return checkComplete.get(); }

    /** @return latest version string without leading 'v', or null if unknown */
    public String getLatestVersion()    { return latestVersion.get(); }

    /** @return GitHub release URL, or null if unknown */
    public String getDownloadUrl()      { return downloadUrl.get(); }

    // ── Internal ───────────────────────────────────────────────────────────

    private void logResult(String current, String latest) {
        final String RESET  = "[0m";
        final String GREEN  = "[32m";
        final String YELLOW = "[33m";
        final String GRAY   = "[90m";
        final String WHITE  = "[97m";
        final String SEP    = GRAY + "  ─────────────────────────────────────────────────" + RESET;

        if (updateAvailable.get()) {
            plugin.getLogger().info(SEP);
            plugin.getLogger().info(YELLOW + "  ⬆  Update Available!" + RESET);
            plugin.getLogger().info(GRAY   + "  Current ...... " + RESET + WHITE  + "v" + current + RESET);
            plugin.getLogger().info(GRAY   + "  Latest ....... " + RESET + GREEN  + "v" + latest  + RESET);
            plugin.getLogger().info(GRAY   + "  Download ..... " + RESET + YELLOW + downloadUrl.get() + RESET);
            plugin.getLogger().info(SEP);
        } else {
            plugin.getLogger().info(GREEN  + "  ✔  NTooltip is up to date (v" + current + ")" + RESET);
        }
    }

    /**
     * Returns {@code true} if {@code candidate} is strictly newer than {@code base}.
     * Compares each dot/dash-separated segment numerically.
     */
    static boolean isNewer(String candidate, String base) {
        int[] c = parseParts(candidate);
        int[] b = parseParts(base);
        int len = Math.max(c.length, b.length);
        for (int i = 0; i < len; i++) {
            int cv = i < c.length ? c[i] : 0;
            int bv = i < b.length ? b[i] : 0;
            if (cv > bv) return true;
            if (cv < bv) return false;
        }
        return false;
    }

    private static int[] parseParts(String version) {
        String[] parts = version.split("[.\\-]");
        int[] result = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try { result[i] = Integer.parseInt(parts[i]); }
            catch (NumberFormatException ignored) { result[i] = 0; }
        }
        return result;
    }
}
