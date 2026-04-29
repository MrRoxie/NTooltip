package com.narva.ntooltip.pack;

import com.narva.ntooltip.NTooltip;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Manages NTooltip's internal state, persisted to {@code plugins/NTooltip/state.json}.
 * Tracks the active global style, installed overrides (with per-tooltip metadata),
 * and other runtime state that must survive plugin restarts.
 */
public final class StateManager {

    private static final String STATE_FILE  = "state.json";
    private static final String README_FILE = "state_readme.txt";
    private static final DateTimeFormatter DT_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private static final String README_CONTENT =
            "NTooltip Internal State File\n"
          + "==============================\n"
          + "This file is managed automatically by NTooltip.\n"
          + "Do NOT edit or delete it — editing may cause unexpected behaviour.\n\n"
          + "Fields:\n"
          + "  active_global_style  — name of the style deployed to the minecraft namespace\n"
          + "  global_source_files  — original filenames (bg/frame) of the active global style\n"
          + "  installed_overrides  — list of override style names currently installed\n"
          + "  override_details     — per-tooltip metadata (bg file, frame file, target, date)\n"
          + "  global_enabled       — whether the global tooltip layer is active\n"
          + "  last_generate        — timestamp of the last /ntooltip generate\n"
          + "  install_target       — which plugin the pack was installed for (ItemsAdder)\n";

    private final NTooltip plugin;
    private final File stateFile;

    // ── State fields ───────────────────────────────────────────────────────

    private String activeGlobalStyle = "";
    private final Map<String, String> globalSourceFiles = new LinkedHashMap<>();
    private final List<String> installedOverrides = new ArrayList<>();

    /** Per-tooltip metadata. Key = style name. */
    private final Map<String, OverrideDetail> overrideDetails = new LinkedHashMap<>();

    private boolean globalEnabled = true;
    private String lastGenerate = "";
    private String lastReloadSync = "";
    private String installTarget = "Standalone";
    private final List<String> migratedGlobals = new ArrayList<>();

    /**
     * Tracks IA item patches. Key = "namespace:item_id", value = tooltipStyleKey.
     * Used to detect and clean up stale patches when entries are removed from overrides.yml.
     */
    private final Map<String, String> iaPatches = new LinkedHashMap<>();

    public StateManager(NTooltip plugin) {
        this.plugin = plugin;
        this.stateFile = new File(plugin.getDataFolder(), STATE_FILE);
        ensureReadme();
        load();
    }

    // ── Getters ────────────────────────────────────────────────────────────

    public String getActiveGlobalStyle()       { return activeGlobalStyle; }
    public Map<String, String> getGlobalSourceFiles() { return Collections.unmodifiableMap(globalSourceFiles); }
    public List<String> getInstalledOverrides() { return Collections.unmodifiableList(installedOverrides); }
    public Map<String, OverrideDetail> getOverrideDetails() { return Collections.unmodifiableMap(overrideDetails); }
    public OverrideDetail getOverrideDetail(String name) { return overrideDetails.get(name); }
    public boolean isGlobalEnabled()           { return globalEnabled; }
    public String getLastGenerate()            { return lastGenerate; }
    public String getLastReloadSync()          { return lastReloadSync; }
    public String getInstallTarget()           { return installTarget; }
    public List<String> getMigratedGlobals()   { return Collections.unmodifiableList(migratedGlobals); }
    public Map<String, String> getIaPatches()  { return Collections.unmodifiableMap(iaPatches); }

    // ── Setters ────────────────────────────────────────────────────────────

    public void setActiveGlobalStyle(String name) {
        this.activeGlobalStyle = name != null ? name : "";
    }

    public void setGlobalSourceFiles(String background, String backgroundMeta,
                                     String frame, String frameMeta) {
        globalSourceFiles.clear();
        globalSourceFiles.put("background",        background);
        globalSourceFiles.put("background_mcmeta", backgroundMeta);
        globalSourceFiles.put("frame",             frame);
        globalSourceFiles.put("frame_mcmeta",      frameMeta);
    }

    public void clearGlobalSourceFiles() { globalSourceFiles.clear(); }

    public void addInstalledOverride(String name) {
        if (!installedOverrides.contains(name)) installedOverrides.add(name);
    }

    public void setOverrideDetail(String name, String bgFile, String frameFile, String target) {
        overrideDetails.put(name, new OverrideDetail(bgFile, frameFile,
                LocalDateTime.now().format(DT_FMT), target));
    }

    public void removeInstalledOverride(String name) {
        installedOverrides.remove(name);
        overrideDetails.remove(name);
    }

    public void setInstalledOverrides(List<String> names) {
        installedOverrides.clear();
        overrideDetails.clear();
        if (names != null) installedOverrides.addAll(names);
    }

    public void setGlobalEnabled(boolean enabled) { this.globalEnabled = enabled; }

    public void updateLastGenerate() {
        this.lastGenerate = LocalDateTime.now().format(DT_FMT);
    }

    public void updateLastReloadSync() {
        this.lastReloadSync = LocalDateTime.now().format(DT_FMT);
    }

    public void setInstallTarget(String target) {
        this.installTarget = target != null ? target : "Standalone";
    }

    public void addMigratedGlobal(String name) {
        if (!migratedGlobals.contains(name)) migratedGlobals.add(name);
    }

    public void setIaPatch(String itemId, String styleKey) {
        iaPatches.put(itemId, styleKey);
    }

    public void removeIaPatch(String itemId) {
        iaPatches.remove(itemId);
    }

    // ── Persistence ────────────────────────────────────────────────────────

    public void load() {
        resetDefaults();
        if (!stateFile.exists()) return;
        try {
            String json = Files.readString(stateFile.toPath(), StandardCharsets.UTF_8);
            parseJson(json);
        } catch (IOException e) {
            plugin.getLogger().warning("[NTooltip] Could not read state.json: " + e.getMessage());
        }
    }

    public void save() {
        try {
            stateFile.getParentFile().mkdirs();
            Files.writeString(stateFile.toPath(), buildJson(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            plugin.getLogger().warning("[NTooltip] Could not write state.json: " + e.getMessage());
        }
    }

    // ── Private helpers ────────────────────────────────────────────────────

    private void resetDefaults() {
        activeGlobalStyle = "";
        globalSourceFiles.clear();
        installedOverrides.clear();
        overrideDetails.clear();
        globalEnabled = true;
        lastGenerate = "";
        lastReloadSync = "";
        installTarget = "ItemsAdder";
        migratedGlobals.clear();
        iaPatches.clear();
    }

    private void ensureReadme() {
        File readme = new File(plugin.getDataFolder(), README_FILE);
        if (!readme.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                Files.writeString(readme.toPath(), README_CONTENT, StandardCharsets.UTF_8);
            } catch (IOException e) {
                plugin.getLogger().warning("[NTooltip] Could not write state_readme.txt: " + e.getMessage());
            }
        }
    }

    // ── JSON serialisation ─────────────────────────────────────────────────

    private String buildJson() {
        StringBuilder sb = new StringBuilder("{\n");
        sb.append("  \"active_global_style\": \"").append(esc(activeGlobalStyle)).append("\",\n");

        sb.append("  \"global_source_files\": {\n");
        String[] srcKeys = {"background", "background_mcmeta", "frame", "frame_mcmeta"};
        for (int i = 0; i < srcKeys.length; i++) {
            String val = globalSourceFiles.get(srcKeys[i]);
            sb.append("    \"").append(srcKeys[i]).append("\": ");
            if (val == null) sb.append("null");
            else sb.append("\"").append(esc(val)).append("\"");
            if (i < srcKeys.length - 1) sb.append(",");
            sb.append("\n");
        }
        sb.append("  },\n");

        sb.append("  \"installed_overrides\": [");
        for (int i = 0; i < installedOverrides.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append("\"").append(esc(installedOverrides.get(i))).append("\"");
        }
        sb.append("],\n");

        // Per-tooltip metadata
        sb.append("  \"override_details\": {\n");
        List<String> detailKeys = new ArrayList<>(overrideDetails.keySet());
        for (int i = 0; i < detailKeys.size(); i++) {
            String k = detailKeys.get(i);
            OverrideDetail d = overrideDetails.get(k);
            sb.append("    \"").append(esc(k)).append("\": {\n");
            sb.append("      \"bg_file\": \"").append(esc(d.bgFile())).append("\",\n");
            sb.append("      \"frame_file\": \"").append(esc(d.frameFile())).append("\",\n");
            sb.append("      \"installed_at\": \"").append(esc(d.installedAt())).append("\",\n");
            sb.append("      \"target\": \"").append(esc(d.target())).append("\"\n");
            sb.append("    }");
            if (i < detailKeys.size() - 1) sb.append(",");
            sb.append("\n");
        }
        sb.append("  },\n");

        sb.append("  \"global_enabled\": ").append(globalEnabled).append(",\n");
        sb.append("  \"last_generate\": \"").append(esc(lastGenerate)).append("\",\n");
        sb.append("  \"last_reload_sync\": \"").append(esc(lastReloadSync)).append("\",\n");
        sb.append("  \"install_target\": \"").append(esc(installTarget)).append("\",\n");

        sb.append("  \"migrated_globals\": [");
        for (int i = 0; i < migratedGlobals.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append("\"").append(esc(migratedGlobals.get(i))).append("\"");
        }
        sb.append("],\n");

        sb.append("  \"ia_patches\": {\n");
        List<String> patchKeys = new ArrayList<>(iaPatches.keySet());
        for (int i = 0; i < patchKeys.size(); i++) {
            String k = patchKeys.get(i);
            sb.append("    \"").append(esc(k)).append("\": \"").append(esc(iaPatches.get(k))).append("\"");
            if (i < patchKeys.size() - 1) sb.append(",");
            sb.append("\n");
        }
        sb.append("  }\n}");
        return sb.toString();
    }

    private void parseJson(String json) {
        activeGlobalStyle = extractString(json, "active_global_style", "");
        globalEnabled     = "true".equals(extractRaw(json, "global_enabled"));
        lastGenerate      = extractString(json, "last_generate", "");
        lastReloadSync    = extractString(json, "last_reload_sync", "");
        installTarget     = extractString(json, "install_target", "Standalone");

        int sfStart = json.indexOf("\"global_source_files\"");
        if (sfStart >= 0) {
            int brace = json.indexOf('{', sfStart);
            if (brace >= 0) {
                int end = findMatchingBrace(json, brace);
                if (end >= 0) {
                    String obj = json.substring(brace, end + 1);
                    for (String k : new String[]{"background", "background_mcmeta", "frame", "frame_mcmeta"}) {
                        globalSourceFiles.put(k, extractStringOrNull(obj, k));
                    }
                }
            }
        }

        installedOverrides.addAll(extractStringArray(json, "installed_overrides"));

        // Per-tooltip details
        int detStart = json.indexOf("\"override_details\"");
        if (detStart >= 0) {
            int brace = json.indexOf('{', detStart);
            if (brace >= 0) {
                int end = findMatchingBrace(json, brace);
                if (end >= 0) {
                    String outer = json.substring(brace + 1, end);
                    // Parse each style entry
                    for (String name : installedOverrides) {
                        int keyIdx = outer.indexOf("\"" + name + "\"");
                        if (keyIdx < 0) continue;
                        int innerBrace = outer.indexOf('{', keyIdx);
                        if (innerBrace < 0) continue;
                        int innerEnd = findMatchingBrace(outer, innerBrace);
                        if (innerEnd < 0) continue;
                        String detail = outer.substring(innerBrace, innerEnd + 1);
                        String bgFile    = extractString(detail, "bg_file",      "background.png");
                        String frameFile = extractString(detail, "frame_file",   "frame.png");
                        String instAt    = extractString(detail, "installed_at", "");
                        String target    = extractString(detail, "target",       "Standalone");
                        overrideDetails.put(name, new OverrideDetail(bgFile, frameFile, instAt, target));
                    }
                }
            }
        }

        migratedGlobals.addAll(extractStringArray(json, "migrated_globals"));

        int patchStart = json.indexOf("\"ia_patches\"");
        if (patchStart >= 0) {
            int brace = json.indexOf('{', patchStart);
            if (brace >= 0) {
                int end = findMatchingBrace(json, brace);
                if (end >= 0) {
                    String obj = json.substring(brace + 1, end);
                    int pos = 0;
                    while (pos < obj.length()) {
                        int q1 = obj.indexOf('"', pos);
                        if (q1 < 0) break;
                        int q2 = obj.indexOf('"', q1 + 1);
                        if (q2 < 0) break;
                        String key = obj.substring(q1 + 1, q2);
                        int colon = obj.indexOf(':', q2 + 1);
                        if (colon < 0) break;
                        int vq1 = obj.indexOf('"', colon + 1);
                        if (vq1 < 0) break;
                        int vq2 = obj.indexOf('"', vq1 + 1);
                        if (vq2 < 0) break;
                        String val = obj.substring(vq1 + 1, vq2);
                        iaPatches.put(key, val);
                        pos = vq2 + 1;
                    }
                }
            }
        }
    }

    // ── Minimal JSON parsing helpers ───────────────────────────────────────

    private String extractString(String json, String key, String def) {
        String search = "\"" + key + "\"";
        int idx = json.indexOf(search);
        if (idx < 0) return def;
        int colon = json.indexOf(':', idx + search.length());
        if (colon < 0) return def;
        int q1 = json.indexOf('"', colon + 1);
        if (q1 < 0) return def;
        int q2 = json.indexOf('"', q1 + 1);
        if (q2 < 0) return def;
        return json.substring(q1 + 1, q2);
    }

    private String extractStringOrNull(String json, String key) {
        String search = "\"" + key + "\"";
        int idx = json.indexOf(search);
        if (idx < 0) return null;
        int colon = json.indexOf(':', idx + search.length());
        if (colon < 0) return null;
        int pos = colon + 1;
        while (pos < json.length() && Character.isWhitespace(json.charAt(pos))) pos++;
        if (json.startsWith("null", pos)) return null;
        if (pos < json.length() && json.charAt(pos) == '"') {
            int q2 = json.indexOf('"', pos + 1);
            if (q2 < 0) return null;
            return json.substring(pos + 1, q2);
        }
        return null;
    }

    private String extractRaw(String json, String key) {
        String search = "\"" + key + "\"";
        int idx = json.indexOf(search);
        if (idx < 0) return "";
        int colon = json.indexOf(':', idx + search.length());
        if (colon < 0) return "";
        int start = colon + 1;
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) start++;
        int end = start;
        while (end < json.length() && json.charAt(end) != ',' && json.charAt(end) != '\n'
                && json.charAt(end) != '}') end++;
        return json.substring(start, end).trim();
    }

    private List<String> extractStringArray(String json, String key) {
        List<String> result = new ArrayList<>();
        String search = "\"" + key + "\"";
        int idx = json.indexOf(search);
        if (idx < 0) return result;
        int bracket = json.indexOf('[', idx + search.length());
        if (bracket < 0) return result;
        int closeBracket = json.indexOf(']', bracket);
        if (closeBracket < 0) return result;
        String inner = json.substring(bracket + 1, closeBracket).trim();
        if (inner.isEmpty()) return result;
        for (String part : inner.split(",")) {
            String trimmed = part.trim();
            if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length() >= 2) {
                result.add(trimmed.substring(1, trimmed.length() - 1));
            }
        }
        return result;
    }

    private int findMatchingBrace(String json, int open) {
        int depth = 0;
        for (int i = open; i < json.length(); i++) {
            if (json.charAt(i) == '{') depth++;
            else if (json.charAt(i) == '}') { depth--; if (depth == 0) return i; }
        }
        return -1;
    }

    private String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    // ── OverrideDetail record ──────────────────────────────────────────────

    /**
     * Per-tooltip metadata stored in state.json under override_details.
     */
    public record OverrideDetail(
            String bgFile,
            String frameFile,
            String installedAt,
            String target
    ) {}
}
