package com.narva.ntooltip.listener;

import com.narva.ntooltip.engine.TooltipApplicator;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;

/**
 * Applies tooltip styles to items when a player picks them up from the ground.
 */
public final class ItemPickupListener implements Listener {

    private final TooltipApplicator applicator;

    /**
     * Constructs an ItemPickupListener.
     *
     * @param applicator the tooltip applicator
     */
    public ItemPickupListener(TooltipApplicator applicator) {
        this.applicator = applicator;
    }

    /**
     * Applies a tooltip to the picked-up item if the entity is a player.
     *
     * @param event the entity pickup event
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPickupItem(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        applicator.applySafe(event.getItem().getItemStack());
    }
}
