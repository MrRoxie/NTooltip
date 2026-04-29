package com.narva.ntooltip.engine;

import com.narva.ntooltip.NTooltip;
import com.narva.ntooltip.config.ConfigManager;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Applies and removes tooltip_style components from items.
 * Uses Paper's {@code ItemMeta#setTooltipStyle(NamespacedKey)}.
 */
public final class TooltipApplicator {

    private static final long CLICK_COOLDOWN_MS = 2000L;

    private final NTooltip plugin;
    private final ConfigManager configManager;
    private final TooltipResolver tooltipResolver;
    private final Map<String, Long> clickCooldowns = new ConcurrentHashMap<>();

    public TooltipApplicator(NTooltip plugin, ConfigManager configManager, TooltipResolver tooltipResolver) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.tooltipResolver = tooltipResolver;
    }

    // ── Primary apply methods ───────────────────────────────────────────────

    public boolean applyTooltip(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        return applyTooltipStyle(item);
    }

    public boolean applyTooltipWithCooldown(ItemStack item, String cooldownKey) {
        long now = System.currentTimeMillis();
        Long last = clickCooldowns.get(cooldownKey);
        if (last != null && now - last < CLICK_COOLDOWN_MS) return false;
        clickCooldowns.put(cooldownKey, now);
        return applyTooltip(item);
    }

    public boolean applySafe(ItemStack item) {
        try { return applyTooltip(item); }
        catch (Exception e) {
            plugin.getLogger().warning("[NTooltip] Error applying tooltip: " + e.getMessage());
            return false;
        }
    }

    // ── Inventory-level methods ─────────────────────────────────────────────

    public int applyToInventory(Player player) {
        return applyToInventoryWithFeedback(player, false);
    }

    public int applyToInventoryWithFeedback(Player player, boolean verbose) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && !item.getType().isAir()) {
                if (applyTooltip(item)) {
                    count++;
                    if (verbose) plugin.debugLog("Applied to " + item.getType() + " for " + player.getName());
                }
            }
        }
        return count;
    }

    public int clearInventory(Player player) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && !item.getType().isAir()) {
                if (removeTooltipStyle(item)) count++;
            }
        }
        return count;
    }

    public int clearAllOnlinePlayers() {
        int count = 0;
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            count += clearInventory(p);
        }
        return count;
    }

    public void applyToAllOnlinePlayers() {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            applyToInventory(p);
        }
    }

    // ── Tooltip style logic ─────────────────────────────────────────────────

    private boolean applyTooltipStyle(ItemStack item) {
        Optional<NamespacedKey> key = tooltipResolver.resolve(item);
        if (key.isEmpty()) return false;

        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;

        // override-existing=false: skip items that already have a tooltip_style,
        // UNLESS there is an explicit override rule configured for this item
        // (e.g. an ItemsAdder item in overrides.yml). Explicit overrides always win.
        if (!configManager.isOverrideExisting() && meta.getTooltipStyle() != null
                && !tooltipResolver.isExplicitOverride(item)) {
            plugin.debugLog("Skipping " + item.getType() + " — already has tooltip_style (no explicit override)");
            return false;
        }

        // Already has the correct style — nothing to do (prevents re-trigger loops)
        if (key.get().equals(meta.getTooltipStyle())) return false;

        meta.setTooltipStyle(key.get());
        item.setItemMeta(meta);
        return true;
    }

    public boolean removeTooltipStyle(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || meta.getTooltipStyle() == null) return false;
        meta.setTooltipStyle(null);
        item.setItemMeta(meta);
        return true;
    }
}
