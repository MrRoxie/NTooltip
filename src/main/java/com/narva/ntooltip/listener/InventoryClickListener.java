package com.narva.ntooltip.listener;

import com.narva.ntooltip.engine.TooltipApplicator;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;

/**
 * Applies tooltip styles to items when a player interacts with inventory slots.
 * Uses a per-slot cooldown to avoid excessive processing on rapid clicks.
 */
public final class InventoryClickListener implements Listener {

    private final TooltipApplicator applicator;

    /**
     * Constructs an InventoryClickListener.
     *
     * @param applicator the tooltip applicator
     */
    public InventoryClickListener(TooltipApplicator applicator) {
        this.applicator = applicator;
    }

    /**
     * Applies tooltips to the clicked slot and cursor item with cooldown protection.
     *
     * @param event the inventory click event
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        String baseKey = player.getUniqueId() + ":" + event.getSlot();
        applicator.applyTooltipWithCooldown(event.getCurrentItem(), baseKey);
        applicator.applyTooltipWithCooldown(event.getCursor(), baseKey + ":cursor");
    }
}
