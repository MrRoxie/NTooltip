package com.narva.ntooltip.config;

import com.narva.ntooltip.NTooltip;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads and caches all values from config.yml.
 * Use {@link #reload()} to re-read from disk.
 */
public final class ConfigManager {

    private static final String KEY_LANGUAGE              = "language";
    private static final String KEY_GLOBAL_ENABLED        = "global-tooltip.enabled";
    private static final String KEY_DEFAULT_STYLE         = "global-tooltip.default-style";
    private static final String KEY_OVERRIDE_EXISTING     = "global-tooltip.override-existing";
    private static final String KEY_DEBUG                 = "settings.debug";
    private static final String KEY_EXCLUDED_MATERIALS    = "settings.excluded-materials";
    private static final String KEY_UPDATE_CHECKER_ENABLED = "update-checker.enabled";
    private static final String KEY_GITHUB_REPO           = "update-checker.github-repo";

    private final NTooltip plugin;

    private String language;
    private boolean globalEnabled;
    private String defaultStyle;
    private boolean overrideExisting;
    private boolean debug;
    private Set<Material> excludedMaterials;
    private boolean updateCheckerEnabled;
    private String githubRepo;

    public ConfigManager(NTooltip plugin) {
        this.plugin = plugin;
        load();
    }

    public void reload() {
        plugin.reloadConfig();
        load();
    }

    private void load() {
        language             = plugin.getConfig().getString(KEY_LANGUAGE, "en");
        globalEnabled        = plugin.getConfig().getBoolean(KEY_GLOBAL_ENABLED, true);
        defaultStyle         = plugin.getConfig().getString(KEY_DEFAULT_STYLE, "");
        overrideExisting     = plugin.getConfig().getBoolean(KEY_OVERRIDE_EXISTING, false);
        debug                = plugin.getConfig().getBoolean(KEY_DEBUG, false);
        excludedMaterials    = loadExcludedMaterials();
        updateCheckerEnabled = plugin.getConfig().getBoolean(KEY_UPDATE_CHECKER_ENABLED, true);
        githubRepo           = plugin.getConfig().getString(KEY_GITHUB_REPO, "NarvaDevelopment/NTooltip");
    }

    private Set<Material> loadExcludedMaterials() {
        Set<Material> result = EnumSet.noneOf(Material.class);
        List<String> list = plugin.getConfig().getStringList(KEY_EXCLUDED_MATERIALS);
        for (String name : list) {
            Material mat = Material.matchMaterial(name);
            if (mat != null) {
                result.add(mat);
            } else {
                plugin.getLogger().warning("[NTooltip] Unknown material in excluded-materials: '" + name + "'");
            }
        }
        if (result.isEmpty()) {
            result.add(Material.AIR);
            result.add(Material.CAVE_AIR);
            result.add(Material.VOID_AIR);
        }
        return result;
    }

    public boolean toggleDebug() {
        debug = !debug;
        plugin.getConfig().set(KEY_DEBUG, debug);
        plugin.saveConfig();
        return debug;
    }

    public String getLanguage()              { return language; }
    public boolean isGlobalEnabled()         { return globalEnabled; }
    public String getDefaultStyle()          { return defaultStyle; }
    public boolean isOverrideExisting()      { return overrideExisting; }
    public boolean isDebug()                 { return debug; }
    public Set<Material> getExcludedMaterials() { return excludedMaterials; }
    public boolean isUpdateCheckerEnabled()  { return updateCheckerEnabled; }
    public String getGithubRepo()            { return githubRepo; }
}
