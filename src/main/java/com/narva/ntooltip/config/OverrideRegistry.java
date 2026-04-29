package com.narva.ntooltip.config;

import com.narva.ntooltip.NTooltip;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Loads item-based tooltip override rules from overrides.yml.
 *
 * <p>Priority order (highest to lowest):
 * <ol>
 *   <li>custom_items — by ItemsAdder PDC item ID</li>
 *   <li>material — by exact Minecraft material</li>
 *   <li>categories — by material group</li>
 * </ol>
 *
 * <p>Oraxen and Nexo support is planned for a future release.
 */
public final class OverrideRegistry {

    private static final String OVERRIDES_FILE    = "overrides.yml";
    private static final String SECTION_CUSTOM    = "overrides.custom_items";
    private static final String SECTION_MATERIAL  = "overrides.material";
    private static final String SECTION_CATEGORIES = "overrides.categories";

    private final NTooltip plugin;

    private Map<String, String> iaOverrides;
    private Map<Material, String> materialOverrides;
    private Map<String, CategoryOverride> categoryOverrides;

    public OverrideRegistry(NTooltip plugin) {
        this.plugin = plugin;
        load();
    }

    public void reload() {
        iaOverrides = new HashMap<>();
        materialOverrides = new EnumMap<>(Material.class);
        categoryOverrides = new HashMap<>();
        load();
    }

    // ── Public resolution API ──────────────────────────────────────────────

    public Optional<String> resolve(ItemStack item) {
        if (item == null || item.getType().isAir()) return Optional.empty();

        Optional<String> custom = resolveCustomItem(item);
        if (custom.isPresent()) return custom;

        String matId = materialOverrides.get(item.getType());
        if (matId != null) return Optional.of(matId);

        return resolveByCategory(item.getType());
    }

    public int getMaterialOverrideCount() { return materialOverrides.size(); }
    public int getCategoryOverrideCount() { return categoryOverrides.size(); }
    public int getCustomItemCount()       { return iaOverrides.size(); }

    public Set<String> getCategoryNames()  { return Collections.unmodifiableSet(categoryOverrides.keySet()); }
    public CategoryOverride getCategory(String name) { return categoryOverrides.get(name); }
    public Map<Material, String> getAllMaterialOverrides() { return Collections.unmodifiableMap(materialOverrides); }
    public Map<String, String>   getAllCustomOverrides()   { return Collections.unmodifiableMap(iaOverrides); }

    // ── Internal resolution ────────────────────────────────────────────────

    private Optional<String> resolveCustomItem(ItemStack item) {
        if (!isPluginInstalled("ItemsAdder") || iaOverrides.isEmpty()) return Optional.empty();

        // Use ItemsAdder API — most reliable, works regardless of PDC configuration
        try {
            dev.lone.itemsadder.api.CustomStack cs =
                    dev.lone.itemsadder.api.CustomStack.byItemStack(item);
            if (cs != null) {
                String iaId = cs.getNamespacedID();
                plugin.debugLog("[OverrideRegistry] IA API id='" + iaId + "' | iaOverrides=" + iaOverrides);
                String tooltip = iaOverrides.get(iaId);
                if (tooltip != null) return Optional.of(tooltip);
            }
        } catch (Exception e) {
            plugin.debugLog("[OverrideRegistry] IA API lookup failed: " + e.getMessage());
        }

        return Optional.empty();
    }

    private Optional<String> resolveByCategory(Material material) {
        for (CategoryOverride cat : categoryOverrides.values()) {
            if (cat.materials().contains(material)) {
                return Optional.of(cat.tooltipId());
            }
        }
        return Optional.empty();
    }

    private boolean isPluginInstalled(String name) {
        return plugin.getServer().getPluginManager().getPlugin(name) != null;
    }

    // ── Loading ────────────────────────────────────────────────────────────

    private void load() {
        iaOverrides       = new HashMap<>();
        materialOverrides = new EnumMap<>(Material.class);
        categoryOverrides = new HashMap<>();

        File file = new File(plugin.getDataFolder(), OVERRIDES_FILE);
        if (!file.exists()) return;

        FileConfiguration config = YamlConfiguration.loadConfiguration(file);

        loadCustomItems(config);
        loadMaterials(config);
        loadCategories(config);

        if (plugin.getConfigManager().isDebug()) {
            plugin.getLogger().info("[NTooltip] Overrides loaded — IA: " + iaOverrides.size()
                    + " | Material: " + materialOverrides.size()
                    + " | Categories: " + categoryOverrides.size());
        }
    }

    private void loadCustomItems(FileConfiguration config) {
        var section = config.getConfigurationSection(SECTION_CUSTOM + ".itemsadder");
        if (section == null) {
            plugin.debugLog("[OverrideRegistry] custom_items.itemsadder section is null — no IA overrides loaded.");
            return;
        }
        // getKeys(true) + filter for leaf values avoids Bukkit splitting on ':' in keys
        for (String relPath : section.getKeys(true)) {
            // Skip intermediate sections — only process leaf strings
            if (section.isConfigurationSection(relPath)) continue;
            String tooltipId = section.getString(relPath);
            plugin.debugLog("[OverrideRegistry] Loading IA override: key='" + relPath + "' tooltip='" + tooltipId + "'");
            if (tooltipId != null && !tooltipId.isBlank()) {
                iaOverrides.put(relPath, tooltipId);
            }
        }
        plugin.debugLog("[OverrideRegistry] Loaded " + iaOverrides.size() + " IA override(s): " + iaOverrides.keySet());
    }

    private void loadMaterials(FileConfiguration config) {
        var section = config.getConfigurationSection(SECTION_MATERIAL);
        if (section == null) return;
        for (String matName : section.getKeys(false)) {
            Material mat = Material.matchMaterial(matName.toUpperCase());
            if (mat == null) {
                plugin.getLogger().warning("[NTooltip] Unknown material in overrides.yml: '" + matName + "'");
                continue;
            }
            String tooltipId = section.getString(matName);
            if (tooltipId != null && !tooltipId.isBlank()) {
                materialOverrides.put(mat, tooltipId);
            }
        }
    }

    private void loadCategories(FileConfiguration config) {
        var section = config.getConfigurationSection(SECTION_CATEGORIES);
        if (section == null) return;
        for (String catName : section.getKeys(false)) {
            String tooltipId = config.getString(SECTION_CATEGORIES + "." + catName + ".tooltip-id");
            if (tooltipId == null || tooltipId.isBlank()) continue;
            Set<Material> materials = new HashSet<>();
            for (String matName : config.getStringList(SECTION_CATEGORIES + "." + catName + ".materials")) {
                Material mat = Material.matchMaterial(matName.toUpperCase());
                if (mat != null) {
                    materials.add(mat);
                } else {
                    plugin.getLogger().warning("[NTooltip] Unknown material in category '" + catName + "': " + matName);
                }
            }
            categoryOverrides.put(catName, new CategoryOverride(tooltipId, Collections.unmodifiableSet(materials)));
        }
    }

    public record CategoryOverride(String tooltipId, Set<Material> materials) {}
}
