package com.narva.ntooltip;

import com.narva.ntooltip.command.NTooltipCommand;
import com.narva.ntooltip.config.ConfigManager;
import com.narva.ntooltip.config.OverrideRegistry;
import com.narva.ntooltip.config.TooltipRegistry;
import com.narva.ntooltip.engine.TooltipApplicator;
import com.narva.ntooltip.engine.TooltipResolver;
import com.narva.ntooltip.listener.CraftListener;
import com.narva.ntooltip.listener.CreativePickListener;
import com.narva.ntooltip.listener.InventorySlotChangeListener;
import com.narva.ntooltip.listener.InventoryClickListener;
import com.narva.ntooltip.listener.InventoryOpenListener;
import com.narva.ntooltip.listener.ItemPickupListener;
import com.narva.ntooltip.listener.PlayerJoinListener;
import com.narva.ntooltip.pack.PackGenerator;
import com.narva.ntooltip.pack.PluginMode;
import com.narva.ntooltip.pack.StateManager;
import com.narva.ntooltip.pack.StyleRegistry;
import com.narva.ntooltip.util.MessageManager;
import com.narva.ntooltip.util.UpdateChecker;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Main plugin class for NTooltip.
 * Initializes all subsystems and wires them together.
 */
public final class NTooltip extends JavaPlugin {

    private static NTooltip instance;

    private PluginMode pluginMode;
    private UpdateChecker updateChecker;
    private MessageManager messageManager;
    private ConfigManager configManager;
    private TooltipRegistry tooltipRegistry;
    private OverrideRegistry overrideRegistry;
    private TooltipResolver tooltipResolver;
    private TooltipApplicator tooltipApplicator;
    private StateManager stateManager;
    private StyleRegistry styleRegistry;
    private PackGenerator packGenerator;

    /** @return the singleton plugin instance */
    public static NTooltip getInstance() { return instance; }

    @Override
    public void onEnable() {
        instance = this;

        // 1–2. Save default resource files
        saveDefaultConfig();
        saveResourceIfAbsent("tooltips.yml");
        saveResourceIfAbsent("overrides.yml");
        // Message files are always refreshed from the jar so color/key changes take effect
        saveResource("messages/messages_en.yml", true);
        saveResource("messages/messages_tr.yml", true);
        saveResource("messages/messages_de.yml", true);
        saveResource("messages/messages_fr.yml", true);
        saveResource("messages/messages_es.yml", true);
        saveResource("messages/messages_pt.yml", true);

        // 3. Create runtime folders and README files
        createPluginFolders();

        // 4–12. Boot subsystems
        messageManager    = new MessageManager(this);
        configManager     = new ConfigManager(this);
        tooltipRegistry   = new TooltipRegistry(this);
        overrideRegistry  = new OverrideRegistry(this);
        tooltipResolver   = new TooltipResolver(this, configManager, tooltipRegistry, overrideRegistry);
        tooltipApplicator = new TooltipApplicator(this, configManager, tooltipResolver);
        stateManager      = new StateManager(this);
        styleRegistry     = new StyleRegistry(this, stateManager);
        packGenerator     = new PackGenerator(this, styleRegistry, stateManager);

        // 13. Detect plugin mode
        var pm13 = getServer().getPluginManager();
        boolean hasIA13     = pm13.getPlugin("ItemsAdder") != null;
        boolean hasOraxen13 = pm13.getPlugin("Oraxen") != null;
        boolean hasNexo13   = pm13.getPlugin("Nexo") != null;
        pluginMode = (hasIA13 || hasOraxen13 || hasNexo13) ? PluginMode.ITEMS_ADDER : PluginMode.STANDALONE;

        // 14. Print startup banner
        printStartupBanner();

        // 15. Start async update check
        updateChecker = new UpdateChecker(this);
        updateChecker.checkAsync();

        // 16. Register listeners and commands
        registerListeners();
        registerCommands();
    }

    @Override
    public void onDisable() {
        getLogger().info("[NTooltip] Plugin disabled.");
    }

    // ── Public API ─────────────────────────────────────────────────────────

    /**
     * Reloads configuration. If structural changes are detected (default-style or
     * enabled flag changed) a full generate is triggered; otherwise only internal
     * registries are refreshed.
     *
     * <p>Called by {@code /ntooltip reload}.
     *
     * @param sender the command sender to report the outcome to (may be console)
     */
    public void reload(org.bukkit.command.CommandSender sender) {
        reloadConfig();
        configManager.reload();
        messageManager.reload();

        String configDefault  = configManager.getDefaultStyle();
        boolean configEnabled = configManager.isGlobalEnabled();

        String stateDefault  = stateManager.getActiveGlobalStyle();
        boolean stateEnabled = stateManager.isGlobalEnabled();

        boolean needsGenerate = !configDefault.equals(stateDefault)
                || configEnabled != stateEnabled;

        if (stateEnabled) {
            tooltipApplicator.clearAllOnlinePlayers();
        }

        if (needsGenerate) {
            getServer().getScheduler().runTaskAsynchronously(this,
                    () -> packGenerator.generate(sender));
        } else {
            tooltipRegistry.reload();
            overrideRegistry.reload();
            if (configEnabled) {
                tooltipApplicator.applyToAllOnlinePlayers();
                getServer().getOnlinePlayers().forEach(p -> p.updateInventory());
            }
            // Patch IA item configs in case custom_items overrides changed
            if (getServer().getPluginManager().getPlugin("ItemsAdder") != null) {
                final org.bukkit.command.CommandSender finalSender = sender;
                getServer().getScheduler().runTaskAsynchronously(this,
                        () -> packGenerator.patchIaConfigsOnly(finalSender));
            }
        }
    }

    /**
     * Lightweight internal reload — refreshes all registries from disk.
     * Called by {@link PackGenerator#generate} via {@code syncAfterGenerate()}.
     */
    public void reloadInternals() {
        reloadConfig();
        messageManager.reload();
        configManager.reload();
        tooltipRegistry.reload();
        overrideRegistry.reload();
    }

    /**
     * Logs a debug message if debug mode is enabled.
     */
    public void debugLog(String message) {
        if (configManager != null && configManager.isDebug()) {
            getLogger().info("[DEBUG] " + message);
        }
    }

    // ── Initialization helpers ──────────────────────────────────────────────

    private void saveResourceIfAbsent(String resourcePath) {
        File target = new File(getDataFolder(), resourcePath);
        if (!target.exists()) saveResource(resourcePath, false);
    }

    private void createPluginFolders() {
        String lang = getConfig().getString("language", "en").toLowerCase();
        boolean turkish = "tr".equals(lang);

        File globalDir = new File(getDataFolder(), "textures/global");
        globalDir.mkdirs();
        writeReadmeIfAbsent(globalDir, turkish ? buildGlobalReadmeTr() : buildGlobalReadmeEn());

        File overridesDir = new File(getDataFolder(), "textures/overrides");
        overridesDir.mkdirs();
        writeReadmeIfAbsent(overridesDir, turkish ? buildOverridesReadmeTr() : buildOverridesReadmeEn());
    }

    private void writeReadmeIfAbsent(File dir, String content) {
        File readme = new File(dir, "README.txt");
        if (!readme.exists()) {
            try { Files.writeString(readme.toPath(), content, StandardCharsets.UTF_8); }
            catch (IOException e) { getLogger().warning("[NTooltip] Could not write README: " + e.getMessage()); }
        }
    }

    // ── README builders (English) ───────────────────────────────────────────

    private String buildGlobalReadmeEn() {
        return "NTooltip — Global Tooltip Folder\n"
             + "==================================\n\n"
             + "Place your global tooltip texture files here.\n"
             + "NTooltip will detect them, normalize their names,\n"
             + "and deploy them to the resource pack automatically.\n\n"
             + "Required files:\n"
             + "  A PNG whose name contains 'background'  (e.g. dark-background.png)\n"
             + "  A PNG whose name contains 'frame'       (e.g. dark-frame.png)\n\n"
             + "Optional files:\n"
             + "  *-background.png.mcmeta  — enables animated background\n"
             + "  *-frame.png.mcmeta       — enables animated frame\n\n"
             + "Rules:\n"
             + "  • Only ONE background PNG and ONE frame PNG are allowed.\n"
             + "    If multiple background or frame files are found, generate aborts.\n"
             + "  • After /ntooltip generate, this folder is cleared automatically.\n"
             + "    Files are already deployed to the pack — no need to keep them here.\n\n"
             + "Workflow:\n"
             + "  1. Drop your PNG(s) here.\n"
             + "  2. Run: /ntooltip generate\n"
             + "  3. Share/reload the resource pack with players.\n\n"
             + "When to use generate vs reload:\n"
             + "  /ntooltip generate — when you change textures or the default-style setting\n"
             + "  /ntooltip reload   — when you change overrides.yml or tooltips.yml only\n\n"
             + "Discord:        discord.gg/narvastudio  (still being set up)\n"
             + "Author Discord: sRoXieS\n";
    }

    private String buildOverridesReadmeEn() {
        return "NTooltip — Override Tooltip Folder\n"
             + "====================================\n\n"
             + "Create a subfolder for each per-item tooltip style.\n"
             + "The folder name becomes the tooltip style ID referenced in overrides.yml.\n\n"
             + "Correct structure:\n"
             + "  overrides/\n"
             + "  ├── gold/\n"
             + "  │   ├── gold-background.png\n"
             + "  │   └── gold-frame.png\n"
             + "  └── epic/\n"
             + "      ├── epic-bg.png\n"
             + "      └── epic-border.png\n\n"
             + "WRONG — files placed directly here:\n"
             + "  overrides/\n"
             + "  ├── background.png   <-- ERROR: must be inside a subfolder\n"
             + "  └── frame.png        <-- ERROR: must be inside a subfolder\n\n"
             + "Rules (per subfolder):\n"
             + "  • Exactly ONE PNG whose name contains 'background'.\n"
             + "  • Exactly ONE PNG whose name contains 'frame'.\n"
             + "  • Optional: matching .mcmeta files for animation.\n"
             + "  • If multiple background or frame files are found, that style is skipped.\n\n"
             + "Linking styles to items (overrides.yml):\n"
             + "  material:\n"
             + "    DIAMOND_SWORD: gold\n"
             + "  categories:\n"
             + "    weapons:\n"
             + "      tooltip-id: epic\n"
             + "      materials: [NETHERITE_SWORD, IRON_SWORD]\n\n"
             + "Workflow:\n"
             + "  1. Create your subfolder(s) with PNG files.\n"
             + "  2. Reference them in overrides.yml.\n"
             + "  3. Run: /ntooltip generate\n"
             + "  4. Share/reload the resource pack with players.\n\n"
             + "Note: override tooltips require ProtocolLib to work in creative inventory.\n\n"
             + "Discord:        discord.gg/narvastudio  (still being set up)\n"
             + "Author Discord: sRoXieS\n";
    }

    // ── README builders (Turkish) ───────────────────────────────────────────

    private String buildGlobalReadmeTr() {
        return "NTooltip — Global Tooltip Klasörü\n"
             + "====================================\n\n"
             + "Global tooltip doku dosyalarınızı buraya atın.\n"
             + "NTooltip dosyaları otomatik algılayacak, isimlerini normalize edecek\n"
             + "ve kaynak pakete dağıtacaktır.\n\n"
             + "Zorunlu dosyalar:\n"
             + "  'background' içeren bir PNG   (örn. dark-background.png)\n"
             + "  'frame' içeren bir PNG         (örn. dark-frame.png)\n\n"
             + "Opsiyonel dosyalar:\n"
             + "  *-background.png.mcmeta  — animasyonlu arka plan\n"
             + "  *-frame.png.mcmeta       — animasyonlu çerçeve\n\n"
             + "Kurallar:\n"
             + "  • Yalnızca BİR background ve BİR frame PNG dosyasına izin verilir.\n"
             + "    Birden fazla bulunursa generate işlemi durur.\n"
             + "  • /ntooltip generate sonrasında bu klasör otomatik temizlenir.\n"
             + "    Dosyalar zaten pakete kopyalandığından burada tutmaya gerek yoktur.\n\n"
             + "Kullanım adımları:\n"
             + "  1. PNG dosyalarınızı buraya atın.\n"
             + "  2. Çalıştırın: /ntooltip generate\n"
             + "  3. Kaynak paketi oyuncularla paylaşın / yenileyin.\n\n"
             + "Generate vs Reload farkı:\n"
             + "  /ntooltip generate — doku değişince veya default-style ayarı değişince\n"
             + "  /ntooltip reload   — sadece overrides.yml veya tooltips.yml değişince\n\n"
             + "Discord:        discord.gg/narvastudio  (henüz aktif değil)\n"
             + "Yazar Discord:  sRoXieS\n";
    }

    private String buildOverridesReadmeTr() {
        return "NTooltip — Override Tooltip Klasörü\n"
             + "======================================\n\n"
             + "Her tooltip stili için ayrı bir alt klasör oluşturun.\n"
             + "Klasör adı, overrides.yml içinde referans verilen tooltip stil kimliği olur.\n\n"
             + "Doğru yapı:\n"
             + "  overrides/\n"
             + "  ├── gold/\n"
             + "  │   ├── gold-background.png\n"
             + "  │   └── gold-frame.png\n"
             + "  └── epic/\n"
             + "      ├── epic-bg.png\n"
             + "      └── epic-border.png\n\n"
             + "YANLIŞ — dosyaları doğrudan buraya atmak:\n"
             + "  overrides/\n"
             + "  ├── background.png   <-- HATA: alt klasörde olmalı\n"
             + "  └── frame.png        <-- HATA: alt klasörde olmalı\n\n"
             + "Kurallar (her alt klasör için):\n"
             + "  • 'background' içeren tam olarak BİR PNG.\n"
             + "  • 'frame' içeren tam olarak BİR PNG.\n"
             + "  • Animasyon için opsiyonel .mcmeta dosyaları.\n"
             + "  • Birden fazla background veya frame bulunursa o stil atlanır.\n\n"
             + "Stilleri öğelere bağlama (overrides.yml):\n"
             + "  material:\n"
             + "    DIAMOND_SWORD: gold\n"
             + "  categories:\n"
             + "    weapons:\n"
             + "      tooltip-id: epic\n"
             + "      materials: [NETHERITE_SWORD, IRON_SWORD]\n\n"
             + "Kullanım adımları:\n"
             + "  1. Alt klasörünüzü PNG dosyalarıyla oluşturun.\n"
             + "  2. overrides.yml içinde referans verin.\n"
             + "  3. Çalıştırın: /ntooltip generate\n"
             + "  4. Kaynak paketi oyuncularla paylaşın / yenileyin.\n\n"
             + "Not: Creative envanterde override tooltip görüntülemek için ProtocolLib gerekir.\n\n"
             + "Discord:        discord.gg/narvastudio  (henüz aktif değil)\n"
             + "Yazar Discord:  sRoXieS\n";
    }

    private void registerListeners() {
        var pm = getServer().getPluginManager();
        pm.registerEvents(new PlayerJoinListener(this, tooltipApplicator), this);
        pm.registerEvents(new ItemPickupListener(tooltipApplicator), this);
        pm.registerEvents(new CraftListener(tooltipApplicator), this);
        pm.registerEvents(new InventoryClickListener(tooltipApplicator), this);
        pm.registerEvents(new InventoryOpenListener(tooltipApplicator), this);
        pm.registerEvents(new CreativePickListener(tooltipApplicator), this);
        pm.registerEvents(new InventorySlotChangeListener(this, tooltipApplicator), this);

    }

    private void registerCommands() {
        var cmd = getCommand("ntooltip");
        if (cmd != null) {
            var handler = new NTooltipCommand(this, messageManager);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        } else {
            getLogger().severe("[NTooltip] Failed to register /ntooltip — check plugin.yml.");
        }
    }

    private void printStartupBanner() {
        final String RESET  = "\u001B[0m";
        final String BOLD   = "\u001B[1m";
        final String CYAN   = "\u001B[36m";
        final String BCYAN  = "\u001B[96m";
        final String GREEN  = "\u001B[32m";
        final String YELLOW = "\u001B[33m";
        final String RED    = "\u001B[31m";
        final String GRAY   = "\u001B[90m";
        final String WHITE  = "\u001B[97m";
        final String MAGENTA = "\u001B[35m";

        var pm = getServer().getPluginManager();
        boolean hasIA     = pm.getPlugin("ItemsAdder") != null;
        boolean hasOraxen = pm.getPlugin("Oraxen") != null;
        boolean hasNexo   = pm.getPlugin("Nexo") != null;

        String langDisplay  = switch (configManager.getLanguage().toLowerCase()) {
            case "tr" -> "Türkçe";
            case "de" -> "Deutsch";
            case "fr" -> "Français";
            case "es" -> "Español";
            case "pt" -> "Português";
            default   -> "English";
        };
        String defaultStyle  = configManager.getDefaultStyle().isBlank()
                ? GRAY + "(not set)" + RESET : WHITE + configManager.getDefaultStyle() + RESET;
        String globalState   = configManager.isGlobalEnabled() ? GREEN + "ENABLED" + RESET : RED + "DISABLED" + RESET;
        String debugState    = configManager.isDebug() ? YELLOW + "ON" + RESET : GRAY + "OFF" + RESET;
        String overrideState = configManager.isOverrideExisting() ? YELLOW + "true" + RESET : GRAY + "false" + RESET;
        boolean standalone   = pluginMode == PluginMode.STANDALONE;
        String modeState     = standalone
                ? "[35m" + "STANDALONE" + RESET
                : GREEN   + "ITEMS_ADDER" + RESET;
        String iaState       = hasIA     ? GREEN + "DETECTED ✔" + RESET : GRAY + "not detected" + RESET;
        String oraxenState   = hasOraxen ? YELLOW + "DETECTED (not supported yet)" + RESET : GRAY + "not detected" + RESET;
        String nexoState     = hasNexo   ? YELLOW + "DETECTED (not supported yet)" + RESET : GRAY + "not detected" + RESET;
        String sep = GRAY + "  ─────────────────────────────────────────────────" + RESET;

        getLogger().info(CYAN + "╔═══════════════════════════════════════════════════╗" + RESET);
        getLogger().info(CYAN + "║  " + RESET + BOLD + BCYAN + "              NTooltip v" + getPluginMeta().getVersion() + RESET + CYAN + "                    ║" + RESET);
        getLogger().info(CYAN + "║  " + RESET + GRAY + "           by Narva Development                  " + CYAN + "║" + RESET);
        getLogger().info(CYAN + "╚═══════════════════════════════════════════════════╝" + RESET);
        getLogger().info(GRAY + "  Mode .................. " + RESET + modeState);
        getLogger().info(GRAY + "  Language .............. " + RESET + WHITE + langDisplay + RESET);
        getLogger().info(GRAY + "  Global tooltip ........ " + RESET + globalState);
        getLogger().info(GRAY + "  Default style ......... " + RESET + defaultStyle);
        getLogger().info(GRAY + "  Override existing ..... " + RESET + overrideState);
        getLogger().info(GRAY + "  Debug mode ............ " + RESET + debugState);
        getLogger().info(sep);
        getLogger().info(GRAY + "  Loaded tooltips ....... " + RESET + CYAN + tooltipRegistry.size() + RESET);
        getLogger().info(GRAY + "  Material overrides .... " + RESET + CYAN + overrideRegistry.getMaterialOverrideCount() + RESET);
        getLogger().info(GRAY + "  Category overrides .... " + RESET + CYAN + overrideRegistry.getCategoryOverrideCount() + RESET);
        getLogger().info(GRAY + "  Custom item overrides . " + RESET + CYAN + overrideRegistry.getCustomItemCount() + RESET);
        getLogger().info(sep);
        getLogger().info(GRAY + "  ItemsAdder ............ " + RESET + iaState);
        getLogger().info(GRAY + "  Oraxen ................ " + RESET + oraxenState);
        getLogger().info(GRAY + "  Nexo .................. " + RESET + nexoState);
        getLogger().info(sep);
        if (standalone) {
            getLogger().info("[35m" + "  Run /ntooltip generate to build your resource pack." + RESET);
            getLogger().info("[35m" + "  Upload the ZIP from plugins/NTooltip/output/ to a host" + RESET);
            getLogger().info("[35m" + "  and add it to server.properties as resource-pack." + RESET);
            getLogger().info(sep);
        }
        getLogger().info(GRAY + "  Discord ............... " + RESET + WHITE + "discord.gg/narvastudio" + RESET + GRAY + "  (still being set up)" + RESET);
        getLogger().info(GRAY + "  Author Discord ........ " + RESET + WHITE + "sRoXieS" + RESET);
        getLogger().info(sep);
        getLogger().info(GREEN + "  NTooltip is ready!" + RESET);
    }

    // ── Getters ─────────────────────────────────────────────────────────────

    public PluginMode getPluginMode()               { return pluginMode; }
    public UpdateChecker getUpdateChecker()         { return updateChecker; }
    public MessageManager getMessageManager()       { return messageManager; }
    public ConfigManager getConfigManager()         { return configManager; }
    public TooltipRegistry getTooltipRegistry()     { return tooltipRegistry; }
    public OverrideRegistry getOverrideRegistry()   { return overrideRegistry; }
    public TooltipResolver getTooltipResolver()     { return tooltipResolver; }
    public TooltipApplicator getTooltipApplicator() { return tooltipApplicator; }
    public StateManager getStateManager()           { return stateManager; }
    public StyleRegistry getStyleRegistry()         { return styleRegistry; }
    public PackGenerator getPackGenerator()         { return packGenerator; }
}
