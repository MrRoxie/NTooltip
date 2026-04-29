package com.narva.ntooltip.config;

import com.narva.ntooltip.NTooltip;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Manages runtime overrides set via /ntooltip set commands.
 * These are stored in player-overrides.yml and take HIGHEST priority
 * over config.yml and overrides.yml. The original config files are never modified.
 */
public final class PlayerOverridesManager {

    private static final String FILE_NAME = "player-overrides.yml";
    private static final String KEY_DEFAULT_STYLE = "default-style";
    private static final String KEY_MATERIAL = "material";
    private static final String KEY_CATEGORIES = "categories";

    private final NTooltip plugin;
    private FileConfiguration config;
    private File file;

    private String defaultStyle;
    private final Map<Material, String> materialOverrides = new EnumMap<>(Material.class);
    private final Map<String, String> categoryTooltipIds = new HashMap<>();

    public PlayerOverridesManager(NTooltip plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), FILE_NAME);
        load();
    }

    public void reload() {
        materialOverrides.clear();
        categoryTooltipIds.clear();
        defaultStyle = null;
        load();
    }

    private void load() {
        if (!file.exists()) {
            config = new YamlConfiguration();
            return;
        }
        config = YamlConfiguration.loadConfiguration(file);
        defaultStyle = config.getString(KEY_DEFAULT_STYLE, null);
        if (defaultStyle != null && defaultStyle.isBlank()) defaultStyle = null;

        var matSection = config.getConfigurationSection(KEY_MATERIAL);
        if (matSection != null) {
            for (String matName : matSection.getKeys(false)) {
                Material mat = Material.matchMaterial(matName);
                if (mat != null) materialOverrides.put(mat, matSection.getString(matName));
            }
        }

        var catSection = config.getConfigurationSection(KEY_CATEGORIES);
        if (catSection != null) {
            for (String catName : catSection.getKeys(false)) {
                String id = catSection.getString(catName + ".tooltip-id");
                if (id != null && !id.isBlank()) categoryTooltipIds.put(catName, id);
            }
        }
    }

    private void save() {
        try { config.save(file); }
        catch (IOException e) { plugin.getLogger().severe("[NTooltip] Failed to save player-overrides.yml: " + e.getMessage()); }
    }

    /** Sets the global default style override. Pass null or "" to clear. */
    public void setDefaultStyle(String id) {
        if (id == null || id.isBlank()) {
            defaultStyle = null;
            config.set(KEY_DEFAULT_STYLE, null);
        } else {
            defaultStyle = id;
            config.set(KEY_DEFAULT_STYLE, id);
        }
        save();
    }

    /** Sets a material-level tooltip override. */
    public void setMaterialOverride(Material mat, String tooltipId) {
        materialOverrides.put(mat, tooltipId);
        config.set(KEY_MATERIAL + "." + mat.name(), tooltipId);
        save();
    }

    /** Sets a category-level tooltip override (the category must exist in overrides.yml). */
    public void setCategoryTooltipId(String category, String tooltipId) {
        categoryTooltipIds.put(category, tooltipId);
        config.set(KEY_CATEGORIES + "." + category + ".tooltip-id", tooltipId);
        save();
    }

    /** Removes a material override. */
    public void removeMaterialOverride(Material mat) {
        materialOverrides.remove(mat);
        config.set(KEY_MATERIAL + "." + mat.name(), null);
        save();
    }

    /** Removes a category override. */
    public void removeCategoryOverride(String category) {
        categoryTooltipIds.remove(category);
        config.set(KEY_CATEGORIES + "." + category, null);
        save();
    }

    public Optional<String> getDefaultStyle() { return Optional.ofNullable(defaultStyle); }
    public Optional<String> getMaterialOverride(Material mat) { return Optional.ofNullable(materialOverrides.get(mat)); }
    public Optional<String> getCategoryTooltipId(String category) { return Optional.ofNullable(categoryTooltipIds.get(category)); }
    public Map<Material, String> getAllMaterialOverrides() { return java.util.Collections.unmodifiableMap(materialOverrides); }
    public Map<String, String> getAllCategoryTooltipIds() { return java.util.Collections.unmodifiableMap(categoryTooltipIds); }
    public boolean hasAnyOverride() { return defaultStyle != null || !materialOverrides.isEmpty() || !categoryTooltipIds.isEmpty(); }
}
