package com.narva.ntooltip.command;

import com.narva.ntooltip.NTooltip;
import com.narva.ntooltip.util.MessageManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;

/**
 * Handles all {@code /ntooltip} subcommands and provides tab completion.
 */
public final class NTooltipCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of(
            "reload", "info", "apply", "clear", "clearall", "generate", "list", "version", "debug", "help"
    );

    private static final List<String> LIST_FILTERS = List.of(
            "tooltips", "materials", "categories", "custom"
    );

    private final NTooltip plugin;
    private final MessageManager messages;

    public NTooltipCommand(NTooltip plugin, MessageManager messages) {
        this.plugin = plugin;
        this.messages = messages;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("narva.ntooltip.admin")) {
            sender.sendMessage(messages.getRaw("no-permission"));
            return true;
        }

        if (args.length == 0) { handleHelp(sender); return true; }

        switch (args[0].toLowerCase()) {
            case "reload"   -> handleReload(sender);
            case "info"     -> handleInfo(sender);
            case "apply"    -> handleApply(sender);
            case "clear"    -> handleClear(sender);
            case "clearall" -> handleClearAll(sender);
            case "generate" -> handleGenerate(sender);
            case "list"     -> handleList(sender, args);
            case "version"  -> handleVersion(sender);
            case "debug"    -> handleDebug(sender);
            case "help"     -> handleHelp(sender);
            default -> sender.sendMessage(messages.getRaw("unknown-subcommand", Map.of("cmd", args[0])));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("narva.ntooltip.admin")) return List.of();
        if (args.length == 1) {
            String partial = args[0].toLowerCase();
            return SUBCOMMANDS.stream().filter(s -> s.startsWith(partial)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("list")) {
            String partial = args[1].toLowerCase();
            return LIST_FILTERS.stream().filter(s -> s.startsWith(partial)).toList();
        }
        return List.of();
    }

    // ── Subcommand handlers ─────────────────────────────────────────────────

    private void handleReload(CommandSender sender) {
        long start = System.currentTimeMillis();
        plugin.reload(sender);
        long elapsed = System.currentTimeMillis() - start;

        sender.sendMessage(messages.getRaw("reload-success", Map.of("ms", String.valueOf(elapsed))));
        sender.sendMessage(messages.getRaw("reload-stats", Map.of(
                "tooltips",   String.valueOf(plugin.getTooltipRegistry().size()),
                "materials",  String.valueOf(plugin.getOverrideRegistry().getMaterialOverrideCount()),
                "categories", String.valueOf(plugin.getOverrideRegistry().getCategoryOverrideCount())
        )));
    }

    private void handleInfo(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.getRaw("not-player"));
            return;
        }

        var item = player.getInventory().getItemInMainHand();
        if (item.getType().isAir()) {
            sender.sendMessage(messages.getRaw("no-item-held"));
            return;
        }

        String decision = plugin.getTooltipResolver().explainResolution(item);
        var meta = item.getItemMeta();
        String currentStyle = (meta != null && meta.getTooltipStyle() != null)
                ? meta.getTooltipStyle().getNamespace() + ":" + meta.getTooltipStyle().getKey()
                : null;

        sender.sendMessage(messages.getRawNoPrefix("info-header"));
        sender.sendMessage(messages.getRaw("info-item", Map.of("material", item.getType().name())));
        sender.sendMessage(messages.getRaw("info-decision", Map.of("decision", decision)));
        if (currentStyle != null) {
            sender.sendMessage(messages.getRaw("info-current-style", Map.of("style", currentStyle)));
        } else {
            sender.sendMessage(messages.getRaw("info-no-style"));
        }
    }

    private void handleApply(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.getRaw("not-player"));
            return;
        }
        int count = plugin.getTooltipApplicator().applyToInventoryWithFeedback(player, true);
        sender.sendMessage(count > 0
                ? messages.getRaw("apply-success", Map.of("count", String.valueOf(count)))
                : messages.getRaw("apply-none"));
    }

    private void handleClear(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.getRaw("not-player"));
            return;
        }
        int count = plugin.getTooltipApplicator().clearInventory(player);
        sender.sendMessage(messages.getRaw("clear-success", Map.of("count", String.valueOf(count))));
    }

    private void handleClearAll(CommandSender sender) {
        int players = plugin.getServer().getOnlinePlayers().size();
        int count   = plugin.getTooltipApplicator().clearAllOnlinePlayers();
        sender.sendMessage(messages.getRaw("clearall-success", Map.of(
                "count",   String.valueOf(count),
                "players", String.valueOf(players)
        )));
    }

    private void handleGenerate(CommandSender sender) {
        sender.sendMessage(messages.getRaw("generate-start"));
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin,
                () -> plugin.getPackGenerator().generate(sender));
    }

    private static final String LIST_SEP = "§6§l" + "▬".repeat(36);

    private void handleList(CommandSender sender, String[] args) {
        String filter = args.length >= 2 ? args[1].toLowerCase() : "all";

        if (!LIST_FILTERS.contains(filter) && !filter.equals("all")) {
            sender.sendMessage(messages.getRaw("list-unknown-filter", Map.of("filter", filter)));
            return;
        }

        var tooltipReg  = plugin.getTooltipRegistry();
        var overrideReg = plugin.getOverrideRegistry();

        // Header — same style as Generate Report
        sender.sendMessage(LIST_SEP);
        sender.sendMessage("§6§l ✦ §r§f§lNTooltip §8| §e§l"
                + messages.getRawNoPrefix("list-header") + " §6§l✦");
        sender.sendMessage(LIST_SEP);

        // ── Tooltips ───────────────────────────────────────────────────────
        if (filter.equals("all") || filter.equals("tooltips")) {
            var tooltips = tooltipReg.getAll();
            sender.sendMessage(messages.getRawNoPrefix("list-tooltips-header",
                    Map.of("count", String.valueOf(tooltips.size()))));
            if (tooltips.isEmpty()) {
                sender.sendMessage(messages.getRawNoPrefix("list-none"));
            } else {
                tooltips.entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .forEach(e -> sender.sendMessage(messages.getRawNoPrefix("list-tooltip-entry",
                                Map.of("id", e.getKey(), "key", e.getValue().toString()))));
            }
        }

        // ── Material overrides ─────────────────────────────────────────────
        if (filter.equals("all") || filter.equals("materials")) {
            var materials = overrideReg.getAllMaterialOverrides();
            sender.sendMessage(messages.getRawNoPrefix("list-materials-header",
                    Map.of("count", String.valueOf(materials.size()))));
            if (materials.isEmpty()) {
                sender.sendMessage(messages.getRawNoPrefix("list-none"));
            } else {
                materials.entrySet().stream()
                        .sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(Enum::name)))
                        .forEach(e -> sender.sendMessage(messages.getRawNoPrefix("list-material-entry",
                                Map.of("material", e.getKey().name(), "tooltip", e.getValue()))));
            }
        }

        // ── Category overrides ─────────────────────────────────────────────
        if (filter.equals("all") || filter.equals("categories")) {
            var catNames = overrideReg.getCategoryNames();
            sender.sendMessage(messages.getRawNoPrefix("list-categories-header",
                    Map.of("count", String.valueOf(catNames.size()))));
            if (catNames.isEmpty()) {
                sender.sendMessage(messages.getRawNoPrefix("list-none"));
            } else {
                catNames.stream().sorted().forEach(name -> {
                    var cat = overrideReg.getCategory(name);
                    sender.sendMessage(messages.getRawNoPrefix("list-category-entry",
                            Map.of("name", name, "tooltip", cat.tooltipId(),
                                    "count", String.valueOf(cat.materials().size()))));
                });
            }
        }

        // ── Custom item overrides (ItemsAdder) ─────────────────────────────
        if (filter.equals("all") || filter.equals("custom")) {
            var custom = overrideReg.getAllCustomOverrides();
            sender.sendMessage(messages.getRawNoPrefix("list-custom-header",
                    Map.of("count", String.valueOf(custom.size()))));
            if (custom.isEmpty()) {
                sender.sendMessage(messages.getRawNoPrefix("list-none"));
            } else {
                custom.entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .forEach(e -> sender.sendMessage(messages.getRawNoPrefix("list-custom-entry",
                                Map.of("item", e.getKey(), "tooltip", e.getValue()))));
            }
        }

        sender.sendMessage(LIST_SEP);
    }

    private void handleVersion(CommandSender sender) {
        sender.sendMessage(messages.getRaw("version-header",
                Map.of("version", plugin.getPluginMeta().getVersion())));
        sender.sendMessage(messages.getRaw("version-plugin",
                Map.of("plugin", detectActivePlugin())));
        sender.sendMessage(messages.getRaw("version-tooltips",
                Map.of("count", String.valueOf(plugin.getTooltipRegistry().size()))));
        sender.sendMessage(messages.getRaw("version-materials",
                Map.of("count", String.valueOf(plugin.getOverrideRegistry().getMaterialOverrideCount()))));
        sender.sendMessage(messages.getRaw("version-categories",
                Map.of("count", String.valueOf(plugin.getOverrideRegistry().getCategoryOverrideCount()))));
        sender.sendMessage(messages.getRaw("version-custom",
                Map.of("count", String.valueOf(plugin.getOverrideRegistry().getCustomItemCount()))));
        sender.sendMessage(messages.getRaw("version-players",
                Map.of("count", String.valueOf(plugin.getServer().getOnlinePlayers().size()))));
        sender.sendMessage(messages.getRaw("version-debug",
                Map.of("status", plugin.getConfigManager().isDebug() ? "ON" : "OFF")));

        // Update checker status
        var checker = plugin.getUpdateChecker();
        if (!plugin.getConfigManager().isUpdateCheckerEnabled()) {
            sender.sendMessage(messages.getRaw("update-disabled"));
        } else if (checker == null || !checker.isCheckComplete()) {
            sender.sendMessage(messages.getRaw("update-pending"));
        } else if (checker.isUpdateAvailable()) {
            sender.sendMessage(messages.getRaw("update-available",
                    Map.of("latest", checker.getLatestVersion(),
                           "current", plugin.getPluginMeta().getVersion())));
            if (checker.getDownloadUrl() != null) {
                sender.sendMessage(messages.getRaw("update-available-url",
                        Map.of("url", checker.getDownloadUrl())));
            }
        } else {
            sender.sendMessage(messages.getRaw("update-up-to-date",
                    Map.of("version", plugin.getPluginMeta().getVersion())));
        }
    }

    private void handleDebug(CommandSender sender) {
        boolean state = plugin.getConfigManager().toggleDebug();
        sender.sendMessage(state ? messages.getRaw("debug-on") : messages.getRaw("debug-off"));
    }

    private void handleHelp(CommandSender sender) {
        sender.sendMessage(messages.getRawNoPrefix("help-header"));
        sender.sendMessage(messages.getRawNoPrefix("help-reload"));
        sender.sendMessage(messages.getRawNoPrefix("help-info"));
        sender.sendMessage(messages.getRawNoPrefix("help-apply"));
        sender.sendMessage(messages.getRawNoPrefix("help-clear"));
        sender.sendMessage(messages.getRawNoPrefix("help-clearall"));
        sender.sendMessage(messages.getRawNoPrefix("help-generate"));
        sender.sendMessage(messages.getRawNoPrefix("help-list"));
        sender.sendMessage(messages.getRawNoPrefix("help-version"));
        sender.sendMessage(messages.getRawNoPrefix("help-debug"));
        sender.sendMessage(messages.getRawNoPrefix("help-help"));
        sender.sendMessage(messages.getRawNoPrefix("feedback-note"));
    }

    private String detectActivePlugin() {
        var pm = plugin.getServer().getPluginManager();
        if (pm.getPlugin("ItemsAdder") != null) return "ItemsAdder";
        return "Standalone";
    }
}
