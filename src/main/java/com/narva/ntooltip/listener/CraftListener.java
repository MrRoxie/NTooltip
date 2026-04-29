package com.narva.ntooltip.listener;

import com.narva.ntooltip.engine.TooltipApplicator;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Applies tooltip styles to items produced by crafting.
 */
public final class CraftListener implements Listener {

    private final TooltipApplicator applicator;

    /**
     * Constructs a CraftListener.
     *
     * @param applicator the tooltip applicator
     */
    public CraftListener(TooltipApplicator applicator) {
        this.applicator = applicator;
    }

    /**
     * Applies a tooltip to the crafted item result.
     *
     * @param event the craft item event
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onCraftItem(CraftItemEvent event) {
        applicator.applySafe(event.getCurrentItem());
    }

    /**
     * Applies a tooltip to the prepared craft result so it appears correct in the grid.
     *
     * @param event the prepare item craft event
     */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        ItemStack result = event.getInventory().getResult();
        if (result == null) return;

        applicator.applySafe(result);
        event.getInventory().setResult(result);
    }
}
