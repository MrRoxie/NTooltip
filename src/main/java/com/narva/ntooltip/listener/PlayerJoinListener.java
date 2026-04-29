package com.narva.ntooltip.listener;

import com.narva.ntooltip.NTooltip;
import com.narva.ntooltip.engine.TooltipApplicator;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.Map;

/**
 * Applies tooltip styles to a player's inventory when they join the server.
 * A delayed second pass runs 1 second later to handle ItemsAdder item initialization.
 */
public final class PlayerJoinListener implements Listener {

    private final NTooltip plugin;
    private final TooltipApplicator applicator;

    /**
     * Constructs a PlayerJoinListener.
     *
     * @param plugin     the NTooltip plugin instance
     * @param applicator the tooltip applicator
     */
    public PlayerJoinListener(NTooltip plugin, TooltipApplicator applicator) {
        this.plugin = plugin;
        this.applicator = applicator;
    }

    /**
     * Applies tooltips immediately on join, then again after a 1-second delay.
     * The delay ensures that custom item plugins (like ItemsAdder) have finished
     * initializing item metadata before the second application pass.
     *
     * @param event the player join event
     */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerJoin(PlayerJoinEvent event) {
        var player = event.getPlayer();

        applicator.applyToInventory(player);

        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;

            applicator.applyToInventory(player);

            // Notify admins if an update is available
            if (player.hasPermission("narva.ntooltip.admin")) {
                var checker = plugin.getUpdateChecker();
                if (checker != null && checker.isCheckComplete() && checker.isUpdateAvailable()) {
                    String latest  = checker.getLatestVersion();
                    String current = plugin.getPluginMeta().getVersion();
                    String url     = checker.getDownloadUrl();
                    var mm = plugin.getMessageManager();
                    player.sendMessage(mm.getRaw("update-available",
                            Map.of("latest", latest, "current", current)));
                    if (url != null) {
                        player.sendMessage(mm.getRaw("update-available-url",
                                Map.of("url", url)));
                    }
                }
            }
        }, 20L);
    }
}
