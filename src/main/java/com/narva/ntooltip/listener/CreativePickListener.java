package com.narva.ntooltip.listener;

import com.narva.ntooltip.engine.TooltipApplicator;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Applies tooltip styles to items obtained via creative mode pick block.
 */
public final class CreativePickListener implements Listener {

    private final TooltipApplicator applicator;

    /**
     * Constructs a CreativePickListener.
     *
     * @param applicator the tooltip applicator
     */
    public CreativePickListener(TooltipApplicator applicator) {
        this.applicator = applicator;
    }

    /**
     * Applies a tooltip to the item placed in the cursor via creative mode.
     *
     * @param event the inventory creative event
     */
    /**
     * Applies tooltip to items picked up or placed in creative mode.
     * Both the cursor item (picked up from creative list) and the current slot item
     * (item being swapped) are processed and explicitly set back so that Paper
     * registers the metadata change before the item reaches the player's inventory.
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onInventoryCreative(InventoryCreativeEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;

        // Item the player is picking up (from creative list or hotbar swap)
        ItemStack cursor = event.getCursor();
        if (cursor != null && !cursor.getType().isAir()) {
            applicator.applySafe(cursor);
            event.setCursor(cursor); // explicit set — ensures Paper sends the modified item
        }

        // Item currently in the affected slot (e.g. being swapped out)
        ItemStack current = event.getCurrentItem();
        if (current != null && !current.getType().isAir()) {
            applicator.applySafe(current);
            event.setCurrentItem(current);
        }
    }
}
