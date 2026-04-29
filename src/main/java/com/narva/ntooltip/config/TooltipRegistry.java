package com.narva.ntooltip.config;

import com.narva.ntooltip.NTooltip;
import com.narva.ntooltip.util.NamespacedKeyUtil;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Loads and caches tooltip style definitions from tooltips.yml.
 * Maps short IDs (e.g., "my_dark") to their {@link NamespacedKey} values.
 */
public final class TooltipRegistry {

    private static final String TOOLTIPS_FILE    = "tooltips.yml";
    private static final String TOOLTIPS_SECTION = "tooltips";

    private final NTooltip plugin;
    private final Map<String, NamespacedKey> registry = new HashMap<>();

    /**
     * Constructs a TooltipRegistry and loads all tooltip definitions.
     *
     * @param plugin the NTooltip plugin instance
     */
    public TooltipRegistry(NTooltip plugin) {
        this.plugin = plugin;
        load();
    }

    /**
     * Reloads tooltip definitions from disk.
     */
    public void reload() {
        registry.clear();
        load();
    }

    /**
     * Looks up a {@link NamespacedKey} by its short tooltip ID.
     *
     * @param id the short tooltip ID (e.g., "my_dark")
     * @return an {@link Optional} containing the key, or empty if not registered
     */
    public Optional<NamespacedKey> getKey(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(registry.get(id));
    }

    /**
     * Returns the number of loaded tooltip definitions.
     *
     * @return the tooltip count
     */
    public int size() {
        return registry.size();
    }

    /**
     * Returns an unmodifiable view of all registered tooltip IDs and their keys.
     *
     * @return map of id to NamespacedKey
     */
    public Map<String, NamespacedKey> getAll() {
        return Collections.unmodifiableMap(registry);
    }

    /**
     * Loads tooltip entries from tooltips.yml into the registry.
     * Invalid entries are logged and skipped.
     */
    private void load() {
        File file = new File(plugin.getDataFolder(), TOOLTIPS_FILE);
        if (!file.exists()) {
            plugin.getLogger().warning("[NTooltip] tooltips.yml not found — no tooltip styles loaded.");
            return;
        }

        FileConfiguration config = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = config.getConfigurationSection(TOOLTIPS_SECTION);

        if (section == null) {
            plugin.getLogger().info("[NTooltip] tooltips.yml 'tooltips:' section is empty.");
            return;
        }

        for (String id : section.getKeys(false)) {
            String raw = section.getString(id);
            if (raw == null || raw.isBlank()) {
                plugin.getLogger().warning("[NTooltip] Empty value for tooltip ID '" + id + "' — skipping.");
                continue;
            }

            Optional<NamespacedKey> key = NamespacedKeyUtil.parse(raw, plugin.getLogger());
            if (key.isPresent()) {
                registry.put(id, key.get());
                if (plugin.getConfigManager().isDebug()) {
                    plugin.getLogger().info("[NTooltip] Registered tooltip: " + id + " -> " + raw);
                }
            }
        }

        plugin.getLogger().info("[NTooltip] Loaded " + registry.size() + " tooltip style(s).");
    }
}
