package com.narva.ntooltip.listener;

import com.narva.ntooltip.engine.TooltipApplicator;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Applies tooltip styles to items when a player opens any inventory.
 * This covers creative inventory browsing, chests, and other containers
 * that are not handled by pick-up or craft events.
 */
public final class InventoryOpenListener implements Listener {

    private final TooltipApplicator applicator;

    /**
     * Constructs an InventoryOpenListener.
     *
     * @param applicator the tooltip applicator
     */
    public InventoryOpenListener(TooltipApplicator applicator) {
        this.applicator = applicator;
    }

    /**
     * Applies tooltips to all items visible in the opened inventory,
     * and re-applies to the player's own inventory.
     *
     * @param event the inventory open event
     */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;

        // Apply to all items in the opened (top) inventory
        for (ItemStack item : event.getInventory().getContents()) {
            applicator.applySafe(item);
        }

        // Re-apply to the player's own inventory (covers creative tab switches)
        applicator.applyToInventory(player);
    }
}
