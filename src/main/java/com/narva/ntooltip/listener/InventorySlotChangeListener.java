package com.narva.ntooltip.listener;

import com.narva.ntooltip.NTooltip;
import com.narva.ntooltip.engine.TooltipApplicator;
import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

/**
 * Applies tooltip styles whenever an item enters a player's inventory slot,
 * covering /give commands, kit plugins, and any other direct inventory writes.
 */
public final class InventorySlotChangeListener implements Listener {

    private final NTooltip plugin;
    private final TooltipApplicator tooltipApplicator;

    public InventorySlotChangeListener(NTooltip plugin, TooltipApplicator tooltipApplicator) {
        this.plugin = plugin;
        this.tooltipApplicator = tooltipApplicator;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSlotChange(PlayerInventorySlotChangeEvent event) {
        plugin.debugLog("[SlotChange] slot=" + event.getSlot() + " player=" + event.getPlayer().getName());
        Player player = event.getPlayer();
        int slot = event.getSlot();

        // 1-tick delay: ensures the item is fully written to the slot before we read it
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            ItemStack item = player.getInventory().getItem(slot);
            if (item == null || item.getType().isAir()) return;
            plugin.debugLog("[SlotChange] applying to " + item.getType() + " in slot " + slot);
            boolean changed = tooltipApplicator.applySafe(item);
            if (changed) {
                // getItem() returns a copy — write the modified item back to the actual slot
                player.getInventory().setItem(slot, item);
            }
        });
    }
}
