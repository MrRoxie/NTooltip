package com.narva.ntooltip.engine;

import com.narva.ntooltip.NTooltip;
import com.narva.ntooltip.config.ConfigManager;
import com.narva.ntooltip.config.OverrideRegistry;
import com.narva.ntooltip.config.TooltipRegistry;
import com.narva.ntooltip.util.NamespacedKeyUtil;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;

import java.util.Optional;

/**
 * Resolves which {@link NamespacedKey} tooltip style should be applied to a given item.
 *
 * <p>Resolution order:
 * <ol>
 *   <li>Override registry (custom item, material, category)</li>
 *   <li>Global default from config.yml (only if registered in tooltips.yml)</li>
 * </ol>
 *
 * <p>Note: The global default-style may be in the minecraft namespace (applied via resource pack),
 * in which case it will not appear in tooltips.yml and {@link #resolveDefault()} returns empty.
 * This is expected and correct — the style is already applied globally.
 */
public final class TooltipResolver {

    private final NTooltip plugin;
    private final ConfigManager configManager;
    private final TooltipRegistry tooltipRegistry;
    private final OverrideRegistry overrideRegistry;

    /**
     * Constructs a TooltipResolver.
     *
     * @param plugin           the NTooltip plugin instance
     * @param configManager    the configuration manager
     * @param tooltipRegistry  the tooltip style registry
     * @param overrideRegistry the override rules registry
     */
    public TooltipResolver(NTooltip plugin,
                           ConfigManager configManager,
                           TooltipRegistry tooltipRegistry,
                           OverrideRegistry overrideRegistry) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.tooltipRegistry = tooltipRegistry;
        this.overrideRegistry = overrideRegistry;
    }

    /**
     * Resolves the tooltip style key for the given item.
     *
     * <p>Returns empty if the item should not receive a tooltip_style component (either because
     * it is air, excluded, global is disabled, or no matching override and no override-level default).
     *
     * @param item the ItemStack to resolve for
     * @return an Optional containing the resolved NamespacedKey, or empty
     */
    public Optional<NamespacedKey> resolve(ItemStack item) {
        if (item == null || item.getType().isAir()) return Optional.empty();
        if (!configManager.isGlobalEnabled()) return Optional.empty();
        if (configManager.getExcludedMaterials().contains(item.getType())) {
            plugin.debugLog("Excluded material: " + item.getType());
            return Optional.empty();
        }

        Optional<String> overrideId = overrideRegistry.resolve(item);
        if (overrideId.isPresent()) {
            Optional<NamespacedKey> key = tooltipRegistry.getKey(overrideId.get());
            if (key.isPresent()) {
                plugin.debugLog("Resolved " + item.getType() + " via override '"
                        + overrideId.get() + "' -> " + NamespacedKeyUtil.toString(key.get()));
                return key;
            }
            plugin.getLogger().warning("[NTooltip] Override ID '" + overrideId.get()
                    + "' not found in tooltips.yml — falling back to global default.");
        }

        return resolveDefault();
    }

    /**
     * Resolves the global default tooltip style.
     * Returns empty if the default is not registered in tooltips.yml
     * (e.g., it is in the minecraft namespace and applied via resource pack).
     *
     * @return an Optional containing the default key, or empty
     */
    public Optional<NamespacedKey> resolveDefault() {
        return tooltipRegistry.getKey(configManager.getDefaultStyle());
    }

    /**
     * Returns true if the item has an explicit override rule configured in overrides.yml
     * (custom item, material, or category). Used to decide whether to overwrite an
     * existing {@code tooltip_style} component set by another plugin (e.g. ItemsAdder).
     *
     * @param item the ItemStack to check
     * @return true if an explicit override exists for this item
     */
    public boolean isExplicitOverride(ItemStack item) {
        return overrideRegistry.resolve(item).isPresent();
    }

    /**
     * Returns a human-readable explanation of how the tooltip was resolved for the given item.
     * Used by {@code /ntooltip info}.
     *
     * @param item the ItemStack to explain
     * @return a plain English decision string
     */
    public String explainResolution(ItemStack item) {
        if (item == null || item.getType().isAir()) return "No item (null or AIR)";
        if (!configManager.isGlobalEnabled()) return "Global tooltip system is DISABLED";
        if (configManager.getExcludedMaterials().contains(item.getType()))
            return "Material excluded: " + item.getType().name();

        Optional<String> overrideId = overrideRegistry.resolve(item);
        if (overrideId.isPresent()) {
            Optional<NamespacedKey> key = tooltipRegistry.getKey(overrideId.get());
            if (key.isPresent())
                return "Override match: '" + overrideId.get()
                        + "' -> " + NamespacedKeyUtil.toString(key.get());
            return "Override match: '" + overrideId.get()
                    + "' (WARNING: ID not in tooltips.yml)";
        }

        String defaultStyle = configManager.getDefaultStyle();
        if (defaultStyle == null || defaultStyle.isBlank())
            return "No override; global default-style not configured";

        Optional<NamespacedKey> defaultKey = tooltipRegistry.getKey(defaultStyle);
        if (defaultKey.isPresent())
            return "Global default: '" + defaultStyle + "' -> " + NamespacedKeyUtil.toString(defaultKey.get());

        // Default style is in minecraft namespace (global layer) — no tooltip_style component needed
        return "Global default: '" + defaultStyle + "' (applied via minecraft namespace resource pack)";
    }
}
