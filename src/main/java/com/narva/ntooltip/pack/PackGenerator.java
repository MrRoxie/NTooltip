package com.narva.ntooltip.pack;

import com.narva.ntooltip.NTooltip;
import com.narva.ntooltip.util.MessageManager;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Generates resource pack files for all registered tooltip styles.
 *
 * <h3>Two texture sources</h3>
 * <ul>
 *   <li>{@code textures/global/} — deployed to the minecraft namespace (changes all tooltips globally)</li>
 *   <li>{@code textures/overrides/} — named subdirectories for per-item tooltip styles</li>
 * </ul>
 *
 * <h3>Supported targets</h3>
 * <ul>
 *   <li><b>ItemsAdder</b> — files go to {@code plugins/ItemsAdder/contents/ntooltip/}</li>
 * </ul>
 *
 */
public final class PackGenerator {

    private static final String R  = "\u001B[0m";
    private static final String GR = "\u001B[90m";

    private static final String GLOBAL_DIR    = "textures/global";
    private static final String OVERRIDES_DIR = "textures/overrides";
    private static final String NAMESPACE     = "ntooltip";
    private static final String MCMETA_EXT    = ".mcmeta";

    private static final String IA_CONTENT_ROOT = "plugins/ItemsAdder/contents/ntooltip";
    private static final String IA_RP_ROOT      = IA_CONTENT_ROOT + "/resourcepack";
    private static final String IA_MC_TEX       = IA_RP_ROOT + "/assets/minecraft/textures/gui/sprites/tooltip";
    private static final String IA_OV_TEX_BASE  = IA_CONTENT_ROOT + "/textures/tooltip";
    private static final String IA_ATLAS_DIR    = IA_RP_ROOT + "/assets/ntooltip/atlases";
    private static final String IA_CONFIGS_DIR  = IA_CONTENT_ROOT + "/configs";

    private static final String ATLAS_JSON =
            "{\n  \"sources\": [{\n"
          + "    \"type\": \"directory\",\n"
          + "    \"source\": \"gui/sprites/tooltip\",\n"
          + "    \"prefix\": \"tooltip/\"\n"
          + "  }]\n}\n";

    private final NTooltip plugin;
    private final StyleRegistry styleRegistry;
    private final StateManager stateManager;
    private final StandalonePackGenerator standaloneGenerator;

    private String reportGlobalStyle   = "(none)";
    private int    reportOverrideCount = 0;
    private int    reportMigratedCount = 0;
    private int    reportConfigUpdates = 0;
    private int    reportWarnings      = 0;
    private int    reportErrors        = 0;
    private String reportRebuildCmd    = "(none)";

    public PackGenerator(NTooltip plugin, StyleRegistry styleRegistry, StateManager stateManager) {
        this.plugin              = plugin;
        this.styleRegistry       = styleRegistry;
        this.stateManager        = stateManager;
        this.standaloneGenerator = new StandalonePackGenerator(plugin, stateManager);
    }

    // ── Public entry points ────────────────────────────────────────────────

    /**
     * Patches ItemsAdder item config YAMLs with tooltip_style entries from overrides.yml.
     * Called by {@code /ntooltip reload} when no texture changes are needed.
     */
    public void patchIaConfigsOnly(CommandSender sender) {
        if (!isInstalled("ItemsAdder")) return;
        resetReport();
        applyTooltipStylesToIaConfigs(sender);
        if (reportConfigUpdates > 0) {
            stateManager.save(); // persist iaPatches before syncAfterGenerate reloads state
            sender.sendMessage(msg("ia-patch-rebuild"));
            triggerRebuild(true, sender);
            syncAfterGenerate();
        }
    }

    public void generate(CommandSender sender) {
        resetReport();

        boolean hasIA     = isInstalled("ItemsAdder");
        boolean hasOraxen = isInstalled("Oraxen");
        boolean hasNexo   = isInstalled("Nexo");

        // Standalone mode: no custom item plugin detected
        if (!hasIA && !hasOraxen && !hasNexo) {
            standaloneGenerator.generate(sender);
            return;
        }

        String target = "ItemsAdder";
        stateManager.setInstallTarget(target);
        reportRebuildCmd = hasIA ? "/iazip" : "(manual)";

        boolean globalEnabled = plugin.getConfigManager().isGlobalEnabled();
        stateManager.setGlobalEnabled(globalEnabled);

        File overridesDir = new File(plugin.getDataFolder(), OVERRIDES_DIR);
        overridesDir.mkdirs();
        if (!validateOverridesFolder(overridesDir, sender)) return;

        List<StyleFolder> overrideFolders = scanOverrideFolders(overridesDir, sender);

        File globalDir = new File(plugin.getDataFolder(), GLOBAL_DIR);
        globalDir.mkdirs();
        StyleFolder globalFolder = null;
        boolean hasNewGlobalFiles = hasTextureFiles(globalDir);

        if (hasNewGlobalFiles) {
            globalFolder = scanGlobalFolder(globalDir, sender);
            if (globalFolder == null) return;
        }

        if (!globalEnabled) {
            String existingGlobal = stateManager.getActiveGlobalStyle();
            if (!existingGlobal.isEmpty()) {
                restoreGlobalToSourceFolder(hasIA, sender);
                deleteDir(resolveGlobalTargetDir(hasIA));
                updateConfigDefaultStyle("");
                stateManager.setActiveGlobalStyle("");
                stateManager.clearGlobalSourceFiles();
            }
            if (!overrideFolders.isEmpty()) {
                installOverrideStyles(overrideFolders, hasIA);
                updateTooltipsYml(overrideFolders, null);
                for (StyleFolder sf : overrideFolders) {
                    styleRegistry.registerOverride(sf.name());
                    stateManager.setOverrideDetail(sf.name(), sf.bgFile().getName(),
                            sf.frameFile().getName(), target);
                    deleteDir(new File(overridesDir, sf.name()));
                }
                reportOverrideCount = stateManager.getInstalledOverrides().size();
            }
            if (hasIA) applyTooltipStylesToIaConfigs(sender);
            stateManager.updateLastGenerate();
            stateManager.save();
            triggerRebuild(hasIA, sender);
            syncAfterGenerate();
            printReport(sender, hasIA);
            return;
        }

        String configDefault  = plugin.getConfigManager().getDefaultStyle().trim();
        String previousGlobal = stateManager.getActiveGlobalStyle();

        if (globalFolder != null) {
            String derivedName = extractTooltipBaseName(globalFolder.bgFile().getName());
            if (derivedName.isEmpty()) {
                derivedName = globalFolder.bgFile().getName().toLowerCase().replace(".png", "");
            }
            String effectiveName = (!configDefault.isEmpty() && !configDefault.equals(previousGlobal))
                    ? configDefault : derivedName;
            configDefault = effectiveName;
            globalFolder = new StyleFolder(effectiveName, globalFolder.bgFile(),
                    globalFolder.frameFile(), globalFolder.bgMeta(), globalFolder.frameMeta());
        }

        if (globalFolder == null && overrideFolders.isEmpty()) {
            if (configDefault.isEmpty() && previousGlobal.isEmpty()) {
                // Truly nothing — no files dropped, no style configured, no state
                // Still patch IA configs in case custom_items entries exist
                if (hasIA) applyTooltipStylesToIaConfigs(sender);
                sender.sendMessage(msg("pack-no-files"));
                return;
            }
            String installedStyle = !configDefault.isEmpty() ? configDefault : previousGlobal;
            if (configDefault.equals(previousGlobal) || configDefault.isEmpty()) {
                // No new textures — but still patch IA item configs if needed
                if (hasIA) {
                    applyTooltipStylesToIaConfigs(sender);
                    if (reportConfigUpdates > 0) {
                        stateManager.updateLastGenerate();
                        stateManager.save();
                        triggerRebuild(true, sender);
                        syncAfterGenerate();
                    }
                }
                sender.sendMessage(msg("pack-already-uptodate", "style", installedStyle));
                return;
            }
            // configDefault changed but no files provided — fall through to promotion logic
        }

        String newGlobalName = (globalFolder != null) ? globalFolder.name()
                : (!configDefault.isEmpty() ? configDefault : previousGlobal);

        boolean globalChanged = !newGlobalName.equals(previousGlobal) && !previousGlobal.isEmpty();

        if (globalChanged) {
            migrateGlobalToOverride(previousGlobal, hasIA, sender);
        }

        List<StyleFolder> toInstallAsOverride = new ArrayList<>();
        for (StyleFolder sf : overrideFolders) {
            if (!sf.name().equals(newGlobalName)) toInstallAsOverride.add(sf);
        }

        if (globalFolder != null) {
            if (!installGlobalStyle(globalFolder, hasIA, sender)) return;
            stateManager.setActiveGlobalStyle(globalFolder.name());
            stateManager.setGlobalSourceFiles(
                    globalFolder.bgFile().getName(),
                    globalFolder.bgMeta().map(File::getName).orElse(null),
                    globalFolder.frameFile().getName(),
                    globalFolder.frameMeta().map(File::getName).orElse(null));
            reportGlobalStyle = globalFolder.name();
            updateConfigDefaultStyle(globalFolder.name());
            cleanSourceFolder(globalDir);

        } else if (!newGlobalName.isEmpty() && newGlobalName.equals(previousGlobal)) {
            reportGlobalStyle = newGlobalName;

        } else if (!newGlobalName.isEmpty()) {
            StyleFolder promoted = findFolderByName(overrideFolders, newGlobalName);
            if (promoted != null) {
                if (!installGlobalStyle(promoted, hasIA, sender)) return;
                stateManager.setActiveGlobalStyle(promoted.name());
                stateManager.setGlobalSourceFiles(
                        promoted.bgFile().getName(),
                        promoted.bgMeta().map(File::getName).orElse(null),
                        promoted.frameFile().getName(),
                        promoted.frameMeta().map(File::getName).orElse(null));
                reportGlobalStyle = promoted.name();
                updateConfigDefaultStyle(promoted.name());
                deleteDir(new File(overridesDir, promoted.name()));
                toInstallAsOverride.remove(promoted);
            } else {
                if (!stateManager.getInstalledOverrides().contains(newGlobalName)) {
                    List<String> valid = new ArrayList<>(stateManager.getInstalledOverrides());
                    sender.sendMessage(msg("pack-style-not-found", "name", newGlobalName));
                    sender.sendMessage(msg("pack-valid-styles",
                            "styles", valid.isEmpty() ? "(none)" : String.join(", ", valid)));
                    sender.sendMessage(msg("pack-generate-cancelled"));
                    reportErrors++;
                    return;
                }
                promoteExistingOverrideToGlobal(newGlobalName, hasIA, sender);
                stateManager.setActiveGlobalStyle(newGlobalName);
                updateConfigDefaultStyle(newGlobalName);
                reportGlobalStyle = newGlobalName;
            }
        }

        if (!toInstallAsOverride.isEmpty()) {
            installOverrideStyles(toInstallAsOverride, hasIA);
            for (StyleFolder sf : toInstallAsOverride) {
                styleRegistry.registerOverride(sf.name());
                stateManager.setOverrideDetail(sf.name(), sf.bgFile().getName(),
                        sf.frameFile().getName(), target);
                deleteDir(new File(overridesDir, sf.name()));
            }
        }
        reportOverrideCount = stateManager.getInstalledOverrides().size();

        updateTooltipsYml(toInstallAsOverride, newGlobalName);
        if (hasIA) applyTooltipStylesToIaConfigs(sender);

        stateManager.updateLastGenerate();
        stateManager.save();

        triggerRebuild(hasIA, sender);
        syncAfterGenerate();
        printReport(sender, hasIA);
    }

    // ── Validation ─────────────────────────────────────────────────────────

    private boolean validateOverridesFolder(File overridesDir, CommandSender sender) {
        File[] files = overridesDir.listFiles(f -> f.isFile() && !f.getName().equals("README.txt"));
        if (files != null && files.length > 0) {
            sender.sendMessage(msg("pack-overrides-bare-1"));
            sender.sendMessage(msg("pack-overrides-bare-2"));
            sender.sendMessage(msg("pack-overrides-bare-3"));
            sender.sendMessage(msg("pack-generate-cancelled"));
            reportErrors++;
            return false;
        }
        return true;
    }

    private boolean hasTextureFiles(File dir) {
        File[] pngs = dir.listFiles(f -> f.isFile() && f.getName().toLowerCase().endsWith(".png"));
        return pngs != null && pngs.length > 0;
    }

    private StyleFolder scanGlobalFolder(File globalDir, CommandSender sender) {
        File[] pngs = globalDir.listFiles(f -> f.isFile() && f.getName().toLowerCase().endsWith(".png")
                && !f.getName().equals("README.txt"));
        if (pngs == null) pngs = new File[0];

        List<File> bgCandidates    = new ArrayList<>();
        List<File> frameCandidates = new ArrayList<>();
        for (File f : pngs) {
            String lower = f.getName().toLowerCase();
            if (lower.contains("background")) bgCandidates.add(f);
            else if (lower.contains("frame")) frameCandidates.add(f);
        }

        if (bgCandidates.size() > 1) {
            String names = bgCandidates.stream().map(File::getName).collect(Collectors.joining(", "));
            sender.sendMessage(msg("pack-global-multi-bg", "files", names));
            reportErrors++;
            return null;
        }
        if (frameCandidates.size() > 1) {
            String names = frameCandidates.stream().map(File::getName).collect(Collectors.joining(", "));
            sender.sendMessage(msg("pack-global-multi-frame", "files", names));
            reportErrors++;
            return null;
        }

        File bgFile    = bgCandidates.isEmpty()    ? null : bgCandidates.get(0);
        File frameFile = frameCandidates.isEmpty() ? null : frameCandidates.get(0);

        if (bgFile == null) {
            sender.sendMessage(msg("pack-global-no-bg"));
            reportErrors++;
            return null;
        }
        if (frameFile == null) {
            sender.sendMessage(msg("pack-global-no-frame"));
            reportErrors++;
            return null;
        }
        File bgMeta    = new File(globalDir, bgFile.getName()    + MCMETA_EXT);
        File frameMeta = new File(globalDir, frameFile.getName() + MCMETA_EXT);
        return new StyleFolder("__global__", bgFile, frameFile,
                bgMeta.exists()    ? Optional.of(bgMeta)    : Optional.empty(),
                frameMeta.exists() ? Optional.of(frameMeta) : Optional.empty());
    }

    private List<StyleFolder> scanOverrideFolders(File overridesDir, CommandSender sender) {
        List<StyleFolder> result = new ArrayList<>();
        File[] dirs = overridesDir.listFiles(File::isDirectory);
        if (dirs == null) return result;

        for (File dir : dirs) {
            String name = dir.getName();
            if (!isValidStyleName(name)) {
                sender.sendMessage(msg("pack-invalid-style", "name", name));
                reportWarnings++;
                continue;
            }

            // Collect background candidates — must be exactly one
            File[] pngs = dir.listFiles(f -> f.isFile() && f.getName().toLowerCase().endsWith(".png"));
            if (pngs == null) pngs = new File[0];

            List<File> bgCandidates    = new ArrayList<>();
            List<File> frameCandidates = new ArrayList<>();
            for (File f : pngs) {
                String lower = f.getName().toLowerCase();
                if (lower.contains("background")) bgCandidates.add(f);
                else if (lower.contains("frame")) frameCandidates.add(f);
            }

            if (bgCandidates.size() > 1) {
                String names = bgCandidates.stream().map(File::getName).collect(Collectors.joining(", "));
                sender.sendMessage(msg("pack-override-multi-bg", "name", name, "files", names));
                reportWarnings++;
                continue;
            }
            if (frameCandidates.size() > 1) {
                String names = frameCandidates.stream().map(File::getName).collect(Collectors.joining(", "));
                sender.sendMessage(msg("pack-override-multi-frame", "name", name, "files", names));
                reportWarnings++;
                continue;
            }

            File bgFile    = bgCandidates.isEmpty()    ? null : bgCandidates.get(0);
            File frameFile = frameCandidates.isEmpty() ? null : frameCandidates.get(0);

            if (bgFile == null) {
                sender.sendMessage(msg("pack-missing-bg", "name", name));
                reportWarnings++;
                continue;
            }
            if (frameFile == null) {
                sender.sendMessage(msg("pack-missing-frame", "name", name));
                reportWarnings++;
                continue;
            }

            File bgMeta    = new File(dir, bgFile.getName()    + MCMETA_EXT);
            File frameMeta = new File(dir, frameFile.getName() + MCMETA_EXT);
            result.add(new StyleFolder(name, bgFile, frameFile,
                    bgMeta.exists()    ? Optional.of(bgMeta)    : Optional.empty(),
                    frameMeta.exists() ? Optional.of(frameMeta) : Optional.empty()));
            plugin.debugLog("Found override style: " + name);
        }
        return result;
    }

    private boolean isValidStyleName(String name) {
        return name.matches("[a-z0-9_\\-]+");
    }

    // ── Global installation ─────────────────────────────────────────────────

    private boolean installGlobalStyle(StyleFolder sf, boolean hasIA, CommandSender sender) {
        try {
            File dest = resolveGlobalTargetDir(hasIA);
            deleteDir(dest);
            dest.mkdirs();
            copyFile(sf.bgFile(),    new File(dest, "background.png"));
            copyFile(sf.frameFile(), new File(dest, "frame.png"));
            sf.bgMeta().ifPresent(f    -> silentCopy(f, new File(dest, "background.png"    + MCMETA_EXT)));
            sf.frameMeta().ifPresent(f -> silentCopy(f, new File(dest, "frame.png"         + MCMETA_EXT)));
            log(GR + "  [Global] Installed '" + sf.name() + "' → " + dest.getPath() + R);
            return true;
        } catch (IOException e) {
            sender.sendMessage(msg("pack-install-error", "error", e.getMessage()));
            reportErrors++;
            return false;
        }
    }

    // ── Migration: global → override ──────────────────────────────────────

    private void migrateGlobalToOverride(String oldGlobal, boolean hasIA, CommandSender sender) {
        if (oldGlobal.isEmpty()) return;
        String safeName = safeOverrideName(oldGlobal);

        java.util.Map<String, String> srcFiles = stateManager.getGlobalSourceFiles();
        String bgOrigName    = srcFiles.getOrDefault("background", null);
        String frameOrigName = srcFiles.getOrDefault("frame",      null);
        if (bgOrigName    == null || bgOrigName.isEmpty())    bgOrigName    = "background.png";
        if (frameOrigName == null || frameOrigName.isEmpty()) frameOrigName = "frame.png";
        if (!bgOrigName.toLowerCase().endsWith(".png"))    bgOrigName    += ".png";
        if (!frameOrigName.toLowerCase().endsWith(".png")) frameOrigName += ".png";

        String bgBaseName = extractTooltipBaseName(bgOrigName);
        if (bgBaseName.isEmpty()) bgBaseName = "background";

        File mcDir = resolveGlobalTargetDir(hasIA);
        File srcBg  = new File(mcDir, "background.png");
        File srcFr  = new File(mcDir, "frame.png");
        File srcBgM = new File(mcDir, "background.png" + MCMETA_EXT);
        File srcFrM = new File(mcDir, "frame.png"      + MCMETA_EXT);

        File dest = new File(IA_OV_TEX_BASE + "/" + safeName);
        dest.mkdirs();
        if (srcBg.exists())  silentCopy(srcBg,  new File(dest, bgOrigName));
        if (srcFr.exists())  silentCopy(srcFr,  new File(dest, frameOrigName));
        if (srcBgM.exists()) silentCopy(srcBgM, new File(dest, bgOrigName    + MCMETA_EXT));
        if (srcFrM.exists()) silentCopy(srcFrM, new File(dest, frameOrigName + MCMETA_EXT));
        writeItemsAdderConfigYmls(new File(IA_CONFIGS_DIR),
                List.of(new StyleFolder(safeName, new File(dest, bgOrigName),
                        new File(dest, frameOrigName), Optional.empty(), Optional.empty())));

        styleRegistry.migrateGlobalToOverride(safeName);
        addToTooltipsYml(safeName, bgBaseName);
        stateManager.setOverrideDetail(safeName, bgOrigName, frameOrigName, stateManager.getInstallTarget());
        reportMigratedCount++;
        reportConfigUpdates++;
        log(GR + "  [Migrate] '" + oldGlobal + "' → override as '" + safeName + "'." + R);
    }

    private void restoreGlobalToSourceFolder(boolean hasIA, CommandSender sender) {
        java.util.Map<String, String> srcFiles = stateManager.getGlobalSourceFiles();
        String bgOrigName    = srcFiles.getOrDefault("background", null);
        String frameOrigName = srcFiles.getOrDefault("frame",      null);
        if (bgOrigName    == null || bgOrigName.isEmpty())    bgOrigName    = "background.png";
        if (frameOrigName == null || frameOrigName.isEmpty()) frameOrigName = "frame.png";
        if (!bgOrigName.toLowerCase().endsWith(".png"))    bgOrigName    += ".png";
        if (!frameOrigName.toLowerCase().endsWith(".png")) frameOrigName += ".png";

        File mcDir     = resolveGlobalTargetDir(hasIA);
        File globalDir = new File(plugin.getDataFolder(), GLOBAL_DIR);
        globalDir.mkdirs();

        File srcBg  = new File(mcDir, "background.png");
        File srcFr  = new File(mcDir, "frame.png");
        File srcBgM = new File(mcDir, "background.png" + MCMETA_EXT);
        File srcFrM = new File(mcDir, "frame.png"      + MCMETA_EXT);

        if (srcBg.exists())  silentCopy(srcBg,  new File(globalDir, bgOrigName));
        if (srcFr.exists())  silentCopy(srcFr,  new File(globalDir, frameOrigName));
        if (srcBgM.exists()) silentCopy(srcBgM, new File(globalDir, bgOrigName    + MCMETA_EXT));
        if (srcFrM.exists()) silentCopy(srcFrM, new File(globalDir, frameOrigName + MCMETA_EXT));
        log(GR + "  [Restore] global files → textures/global/ as '" + bgOrigName + "' / '" + frameOrigName + "'." + R);
    }

    private String safeOverrideName(String name) {
        if (!stateManager.getInstalledOverrides().contains(name)) return name;
        String candidate = name + "_migrated";
        if (!stateManager.getInstalledOverrides().contains(candidate)) return candidate;
        return name + "_old";
    }

    // ── Promote: override → global ─────────────────────────────────────────

    private void promoteExistingOverrideToGlobal(String name, boolean hasIA, CommandSender sender) {
        File mcDir = resolveGlobalTargetDir(hasIA);
        deleteDir(mcDir);
        mcDir.mkdirs();

        String capturedBg    = "background.png";
        String capturedFrame = "frame.png";

        File srcDir = new File(IA_OV_TEX_BASE + "/" + name);
        File srcBg  = findFileContaining(srcDir, "background");
        File srcFr  = findFileContaining(srcDir, "frame");
        if (srcBg != null) {
            capturedBg = srcBg.getName();
            silentCopy(srcBg, new File(mcDir, "background.png"));
            File srcBgM = new File(srcDir, srcBg.getName() + MCMETA_EXT);
            if (srcBgM.exists()) silentCopy(srcBgM, new File(mcDir, "background.png" + MCMETA_EXT));
        }
        if (srcFr != null) {
            capturedFrame = srcFr.getName();
            silentCopy(srcFr, new File(mcDir, "frame.png"));
            File srcFrM = new File(srcDir, srcFr.getName() + MCMETA_EXT);
            if (srcFrM.exists()) silentCopy(srcFrM, new File(mcDir, "frame.png" + MCMETA_EXT));
        }
        deleteDir(srcDir);

        stateManager.setGlobalSourceFiles(capturedBg, null, capturedFrame, null);
        styleRegistry.unregisterOverride(name);
        stateManager.removeInstalledOverride(name);
        removeFromTooltipsYml(name);
        if (hasIA) removeFromItemsAdderConfigYmls(name, new File(IA_CONFIGS_DIR));
        reportConfigUpdates++;
        log(GR + "  [Promote] '" + name + "' → global." + R);
    }

    // ── Override installation ──────────────────────────────────────────────

    private void installOverrideStyles(List<StyleFolder> folders, boolean hasIA) {
        installOverridesItemsAdder(folders);
    }

    private void installOverridesItemsAdder(List<StyleFolder> folders) {
        new File(IA_ATLAS_DIR).mkdirs();
        new File(IA_CONFIGS_DIR).mkdirs();

        for (StyleFolder sf : folders) {
            File dest = new File(IA_OV_TEX_BASE + "/" + sf.name());
            deleteDir(dest);
            dest.mkdirs();
            silentCopy(sf.bgFile(),    new File(dest, sf.bgFile().getName()));
            silentCopy(sf.frameFile(), new File(dest, sf.frameFile().getName()));
            sf.bgMeta().ifPresent(f    -> silentCopy(f, new File(dest, f.getName())));
            sf.frameMeta().ifPresent(f -> silentCopy(f, new File(dest, f.getName())));
            stateManager.addInstalledOverride(sf.name());
            log(GR + "  [IA] override → " + sf.name() + R);
        }

        writeText(new File(IA_ATLAS_DIR, "gui.json"), ATLAS_JSON);
        writeItemsAdderConfigYmls(new File(IA_CONFIGS_DIR), folders);
    }

    // ── Target path resolution ──────────────────────────────────────────────

    private File resolveGlobalTargetDir(boolean hasIA) {
        return new File(IA_MC_TEX);
    }

    // ── ItemsAdder config patching ─────────────────────────────────────────

    /**
     * Reads overrides.yml custom_items.itemsadder section and writes
     * {@code tooltip_style} directly into the matching ItemsAdder config YAML.
     * This makes the tooltip persistent even without NTooltip's event listeners.
     */
    private void applyTooltipStylesToIaConfigs(CommandSender sender) {
        File overridesFile = new File(plugin.getDataFolder(), "overrides.yml");
        if (!overridesFile.exists()) return;

        FileConfiguration overrides = YamlConfiguration.loadConfiguration(overridesFile);
        var iaSection = overrides.getConfigurationSection("overrides.custom_items.itemsadder");

        String commentText = plugin.getMessageManager().getRawNoPrefix("ia-patch-file-comment");
        String plainComment = commentText.replaceAll("§.", "").replaceAll("&.", "");

        // Collect current overrides.yml entries for stale-patch cleanup
        java.util.Set<String> currentItemIds = new java.util.HashSet<>();

        if (iaSection != null) {
            for (String itemId : iaSection.getKeys(false)) {
                String tooltipId = iaSection.getString(itemId);
                if (tooltipId == null || tooltipId.isBlank()) continue;
                currentItemIds.add(itemId);

                String[] parts = itemId.split(":", 2);
                if (parts.length != 2) {
                    sender.sendMessage(msg("ia-patch-invalid-id", "item", itemId));
                    reportWarnings++;
                    continue;
                }
                String namespace = parts[0];
                String itemKey   = parts[1];

                String styleKey = resolveTooltipStyleKey(tooltipId);
                if (styleKey == null) {
                    sender.sendMessage(msg("ia-patch-no-style", "tooltip", tooltipId, "item", itemId));
                    reportWarnings++;
                    continue;
                }

                File nsConfigDir = new File(plugin.getDataFolder().getParentFile(),
                        "ItemsAdder/contents/" + namespace + "/configs");
                if (!nsConfigDir.isDirectory()) {
                    sender.sendMessage(msg("ia-patch-ns-missing", "namespace", namespace));
                    reportWarnings++;
                    continue;
                }

                boolean patched = patchIaItemConfig(nsConfigDir, itemKey, itemId,
                        namespace, styleKey, plainComment, sender);
                if (!patched) {
                    sender.sendMessage(msg("ia-patch-item-missing", "item", itemId, "namespace", namespace));
                    reportWarnings++;
                }
            }
        }

        // Clean up stale patches — entries that were in state.json but no longer in overrides.yml
        for (java.util.Map.Entry<String, String> entry : new java.util.HashMap<>(stateManager.getIaPatches()).entrySet()) {
            if (!currentItemIds.contains(entry.getKey())) {
                String[] parts = entry.getKey().split(":", 2);
                if (parts.length == 2) {
                    File nsConfigDir = new File(plugin.getDataFolder().getParentFile(),
                            "ItemsAdder/contents/" + parts[0] + "/configs");
                    if (nsConfigDir.isDirectory()) {
                        boolean removed = removeTooltipStyleFromIa(nsConfigDir, parts[1], parts[0], entry.getKey(), sender);
                        if (removed) reportConfigUpdates++;
                    }
                }
                stateManager.removeIaPatch(entry.getKey());
            }
        }
    }

    /**
     * Scans all .yml files in {@code configDir} for {@code items.<itemKey>}.
     * When found, sets {@code tooltip_style} under the {@code resource:} block.
     */
    private boolean patchIaItemConfig(File configDir, String itemKey, String fullItemId,
                                      String namespace, String styleKey,
                                      String plainComment, CommandSender sender) {
        List<File> yamls = collectYamls(configDir);
        if (yamls.isEmpty()) return false;

        for (File yaml : yamls) {
            FileConfiguration cfg = YamlConfiguration.loadConfiguration(yaml);
            // Directory already guarantees correct namespace — no info.namespace check needed

            String key = "items." + itemKey;
            if (!cfg.contains(key)) continue;

            String existingItemLevel = cfg.getString(key + ".tooltip_style");
            boolean hasStaleResourceLevel = cfg.contains(key + ".resource.tooltip_style");

            // Already correct — but verify it actually exists in the raw file
            // (handles manual deletions that YamlConfiguration might miss)
            if (styleKey.equals(existingItemLevel) && !hasStaleResourceLevel) {
                try {
                    String rawContent = Files.readString(yaml.toPath(), StandardCharsets.UTF_8);
                    if (rawContent.contains("tooltip_style: " + styleKey)
                            || rawContent.contains("tooltip_style: \"" + styleKey + "\"")) {
                        sender.sendMessage(msg("ia-patch-already-set", "item", fullItemId));
                        return true;
                    }
                    // Value not found in raw file despite YamlConfiguration saying it is — re-write
                } catch (IOException ignored) {}
            }

            // Remove stale resource-level tooltip_style written by older NTooltip versions
            if (hasStaleResourceLevel) {
                cfg.set(key + ".resource.tooltip_style", null);
            }

            cfg.set(key + ".tooltip_style", styleKey);
            try {
                cfg.save(yaml);
                appendInlineComment(yaml, "tooltip_style:", plainComment);
                stateManager.setIaPatch(fullItemId, styleKey);
                sender.sendMessage(msg("ia-patch-success",
                        "item", fullItemId, "style", styleKey, "file", yaml.getName()));
                reportConfigUpdates++;
                return true;
            } catch (IOException e) {
                sender.sendMessage(msg("ia-patch-save-error",
                        "file", yaml.getName(), "error", e.getMessage()));
                reportErrors++;
                return false;
            }
        }
        return false;
    }

    /**
     * Appends {@code # <comment>} inline on the first line containing {@code marker}
     * that has no existing comment.
     */
    /**
     * Recursively collects all {@code .yml} files under {@code root}, including subdirectories.
     */
    private List<File> collectYamls(File root) {
        try (java.util.stream.Stream<java.nio.file.Path> stream = Files.walk(root.toPath())) {
            return stream
                    .filter(p -> !Files.isDirectory(p))
                    .filter(p -> p.toString().toLowerCase().endsWith(".yml"))
                    .map(java.nio.file.Path::toFile)
                    .toList();
        } catch (IOException e) {
            warn("Failed to scan configs dir " + root.getName() + ": " + e.getMessage());
            return List.of();
        }
    }

    private void appendInlineComment(File file, String marker, String comment) {
        try {
            String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            String[] lines = content.split("\n", -1);
            StringBuilder sb = new StringBuilder();
            for (String line : lines) {
                if (line.contains(marker) && !line.contains("#")) {
                    sb.append(line.stripTrailing()).append("  # ").append(comment).append("\n");
                } else {
                    sb.append(line).append("\n");
                }
            }
            String result = sb.toString();
            if (result.endsWith("\n") && !content.endsWith("\n")) {
                result = result.substring(0, result.length() - 1);
            }
            Files.writeString(file.toPath(), result, StandardCharsets.UTF_8);
        } catch (IOException e) {
            warn("Could not add comment to " + file.getName() + ": " + e.getMessage());
        }
    }

    /**
     * Removes the {@code tooltip_style} field from {@code resource:} block of
     * {@code itemKey} in the IA config. Called when an entry is removed from overrides.yml.
     */
    private boolean removeTooltipStyleFromIa(File configDir, String itemKey, String namespace,
                                              String fullItemId, CommandSender sender) {
        List<File> yamls = collectYamls(configDir);
        if (yamls.isEmpty()) return false;

        for (File yaml : yamls) {
            FileConfiguration cfg = YamlConfiguration.loadConfiguration(yaml);

            String key = "items." + itemKey;
            if (!cfg.contains(key)) continue;

            boolean hadResource = cfg.contains(key + ".resource.tooltip_style");
            boolean hadItem     = cfg.contains(key + ".tooltip_style");
            if (!hadResource && !hadItem) return false;

            if (hadResource) cfg.set(key + ".resource.tooltip_style", null);
            if (hadItem)     cfg.set(key + ".tooltip_style", null);

            try {
                cfg.save(yaml);
                removeInlineComment(yaml, "tooltip_style:");
                plugin.debugLog("[IAPatch] Removed tooltip_style from " + fullItemId + " (" + yaml.getName() + ")");
                return true;
            } catch (IOException e) {
                warn("Failed to remove tooltip_style from " + yaml.getName() + ": " + e.getMessage());
                return false;
            }
        }
        return false;
    }

    /**
     * Removes lines that are NTooltip inline comments sitting above {@code marker} lines.
     */
    private void removeInlineComment(File file, String marker) {
        try {
            String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            String[] lines = content.split("\n", -1);
            StringBuilder sb = new StringBuilder();
            for (String line : lines) {
                // Skip the tooltip_style line entirely if it was the one we added
                if (line.contains(marker)) continue;
                sb.append(line).append("\n");
            }
            String result = sb.toString();
            if (!content.endsWith("\n") && result.endsWith("\n")) {
                result = result.substring(0, result.length() - 1);
            }
            Files.writeString(file.toPath(), result, StandardCharsets.UTF_8);
        } catch (IOException e) {
            warn("Could not clean comment from " + file.getName() + ": " + e.getMessage());
        }
    }

    /** Returns the full tooltip_style NamespacedKey string from tooltips.yml, or null if missing. */
    private String resolveTooltipStyleKey(String tooltipId) {
        File tooltipsFile = new File(plugin.getDataFolder(), "tooltips.yml");
        if (!tooltipsFile.exists()) return null;
        return YamlConfiguration.loadConfiguration(tooltipsFile).getString("tooltips." + tooltipId);
    }

    // ── tooltips.yml ───────────────────────────────────────────────────────

    private void updateTooltipsYml(List<StyleFolder> newOverrides, String globalStyleName) {
        File tooltipsFile = new File(plugin.getDataFolder(), "tooltips.yml");
        FileConfiguration config = tooltipsFile.exists()
                ? YamlConfiguration.loadConfiguration(tooltipsFile)
                : new YamlConfiguration();

        boolean changed = false;

        if (globalStyleName != null && !globalStyleName.isEmpty()) {
            String globalKey = "tooltips." + globalStyleName;
            if (config.contains(globalKey)) {
                config.set(globalKey, null);
                changed = true;
                reportConfigUpdates++;
            }
        }

        for (StyleFolder sf : newOverrides) {
            String key   = "tooltips." + sf.name();
            String value = NAMESPACE + ":tooltip/" + sf.name()
                    + "/" + extractTooltipBaseName(sf.bgFile().getName());
            if (!config.contains(key)) {
                config.set(key, value);
                log(GR + "  [tooltips.yml] " + sf.name() + " → " + value + R);
                changed = true;
                reportConfigUpdates++;
            }
        }

        if (changed) {
            try {
                config.save(tooltipsFile);
                prependHeader(tooltipsFile, "# AUTO-MANAGED by NTooltip. Do not edit manually.\n");
                plugin.getTooltipRegistry().reload();
            } catch (IOException e) {
                warn("Failed to save tooltips.yml: " + e.getMessage());
            }
        }
    }

    private void addToTooltipsYml(String styleName, String bgBaseName) {
        File tooltipsFile = new File(plugin.getDataFolder(), "tooltips.yml");
        FileConfiguration config = tooltipsFile.exists()
                ? YamlConfiguration.loadConfiguration(tooltipsFile)
                : new YamlConfiguration();
        String key   = "tooltips." + styleName;
        String value = NAMESPACE + ":tooltip/" + styleName + "/" + bgBaseName;
        if (!config.contains(key)) {
            config.set(key, value);
            try {
                config.save(tooltipsFile);
                prependHeader(tooltipsFile, "# AUTO-MANAGED by NTooltip. Do not edit manually.\n");
            } catch (IOException e) {
                warn("Failed to save tooltips.yml after migration: " + e.getMessage());
            }
        }
    }

    private void removeFromTooltipsYml(String styleName) {
        File tooltipsFile = new File(plugin.getDataFolder(), "tooltips.yml");
        if (!tooltipsFile.exists()) return;
        FileConfiguration config = YamlConfiguration.loadConfiguration(tooltipsFile);
        String key = "tooltips." + styleName;
        if (config.contains(key)) {
            config.set(key, null);
            try {
                config.save(tooltipsFile);
                prependHeader(tooltipsFile, "# AUTO-MANAGED by NTooltip. Do not edit manually.\n");
            } catch (IOException e) {
                warn("Failed to remove '" + styleName + "' from tooltips.yml: " + e.getMessage());
            }
        }
    }

    private void removeFromItemsAdderConfigYmls(String name, File configsDir) {
        File stylesFile = new File(configsDir, "ntooltip_styles.yml");
        if (stylesFile.exists()) {
            FileConfiguration cfg = YamlConfiguration.loadConfiguration(stylesFile);
            String key = "font_images." + name;
            if (cfg.contains(key)) {
                cfg.set(key, null);
                try { cfg.save(stylesFile); }
                catch (IOException e) { warn("Failed to update ntooltip_styles.yml: " + e.getMessage()); }
            }
        }
        File itemFile = new File(configsDir, "ntooltip_item.yml");
        if (itemFile.exists()) {
            FileConfiguration cfg = YamlConfiguration.loadConfiguration(itemFile);
            String key = "items." + name;
            if (cfg.contains(key)) {
                cfg.set(key, null);
                try { cfg.save(itemFile); }
                catch (IOException e) { warn("Failed to update ntooltip_item.yml: " + e.getMessage()); }
            }
        }
    }

    private void prependHeader(File file, String header) throws IOException {
        String existing = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        if (!existing.startsWith(header.trim())) {
            Files.writeString(file.toPath(), header + existing, StandardCharsets.UTF_8);
        }
    }

    // ── config.yml default-style ────────────────────────────────────────────

    private void updateConfigDefaultStyle(String styleName) {
        plugin.reloadConfig();
        plugin.getConfig().set("global-tooltip.default-style", styleName);
        plugin.saveConfig();
        reportConfigUpdates++;
    }

    // ── Source folder cleanup ──────────────────────────────────────────────

    private void cleanSourceFolder(File dir) {
        if (!dir.exists()) return;
        File[] files = dir.listFiles(f -> f.isFile() && !f.getName().equals("README.txt"));
        if (files == null) return;
        for (File f : files) f.delete();
    }

    // ── Post-generate sync ─────────────────────────────────────────────────

    private void syncAfterGenerate() {
        plugin.reloadConfig();
        plugin.getConfigManager().reload();
        plugin.getTooltipRegistry().reload();
        plugin.getOverrideRegistry().reload();
        stateManager.load();
        stateManager.updateLastReloadSync();
        stateManager.save();
    }

    // ── Pack rebuild trigger ───────────────────────────────────────────────

    private void triggerRebuild(boolean hasIA, CommandSender sender) {
        if (hasIA) {
            plugin.getServer().getScheduler().runTask(plugin,
                    () -> plugin.getServer().dispatchCommand(
                            plugin.getServer().getConsoleSender(), "iazip"));
        }
    }

    // ── Generate report ────────────────────────────────────────────────────

    private void printReport(CommandSender sender, boolean hasIA) {
        String rebuildPlain = "/iazip (triggered)";
        String rebuildChat  = "§a/iazip §7(triggered)";

        MessageManager mm  = plugin.getMessageManager();
        String SEP         = "§6§l" + "▬".repeat(36);
        String titleText   = mm.getRawNoPrefix("report-title");

        sender.sendMessage(SEP);
        sender.sendMessage("§6§l ✦ §r§f§lNTooltip §8| §e§l" + titleText + " §6§l✦");
        sender.sendMessage(SEP);
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-global-style"),
                "§f" + reportGlobalStyle));
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-override-styles"),
                "§f" + reportOverrideCount + overrideNames()));
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-migrated"),
                "§f" + reportMigratedCount + migratedNames()));
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-config-updates"),
                "§f" + reportConfigUpdates));
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-warnings"),
                (reportWarnings > 0 ? "§e§l" : "§f") + reportWarnings));
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-errors"),
                (reportErrors > 0 ? "§c§l" : "§a") + reportErrors));
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-pack-rebuild"), rebuildChat));
        sender.sendMessage(row("§a", mm.getRawNoPrefix("report-sync"),
                "§a§l✔ §r§a" + mm.getRawNoPrefix("report-complete")));
        sender.sendMessage(SEP);

        String cSep = "══════════════════════════════════════";
        plugin.getLogger().info(cSep);
        plugin.getLogger().info("  NTooltip — Generate Report");
        plugin.getLogger().info(cSep);
        plugin.getLogger().info(padLog(" Global style",    reportGlobalStyle));
        plugin.getLogger().info(padLog(" Override styles", reportOverrideCount + overrideNamesPlain()));
        plugin.getLogger().info(padLog(" Migrated",        reportMigratedCount + migratedNamesPlain()));
        plugin.getLogger().info(padLog(" Config updates",  String.valueOf(reportConfigUpdates)));
        plugin.getLogger().info(padLog(" Warnings",        String.valueOf(reportWarnings)));
        plugin.getLogger().info(padLog(" Errors",          String.valueOf(reportErrors)));
        plugin.getLogger().info(padLog(" Pack rebuild",    rebuildPlain));
        plugin.getLogger().info(padLog(" Sync",            "Complete"));
        plugin.getLogger().info(cSep);
    }

    /** Formats a report row: label + dot-padding + value, all aligned to a fixed width. */
    private String row(String labelColor, String label, String value) {
        int dots = Math.max(3, 28 - label.length());
        return " " + labelColor + label + " §8" + ".".repeat(dots) + " " + value + "§r";
    }

    private String padLog(String label, Object value) {
        int dots = Math.max(3, 34 - label.length());
        return label + " " + ".".repeat(dots) + " " + value;
    }

    private String overrideNames() {
        List<String> names = new ArrayList<>(stateManager.getInstalledOverrides());
        return names.isEmpty() ? " §7(none)" : " §7(" + String.join("§7, §f", names) + "§7)";
    }

    private String overrideNamesPlain() {
        List<String> names = new ArrayList<>(stateManager.getInstalledOverrides());
        return names.isEmpty() ? " (none)" : " (" + String.join(", ", names) + ")";
    }

    private String migratedNames() {
        List<String> names = stateManager.getMigratedGlobals();
        if (names.isEmpty() || reportMigratedCount == 0) return "";
        int start = Math.max(0, names.size() - reportMigratedCount);
        List<String> recent = names.subList(start, names.size());
        return recent.isEmpty() ? "" : " §7(" + String.join("§7, §f", recent) + "§7)";
    }

    private String migratedNamesPlain() {
        List<String> names = stateManager.getMigratedGlobals();
        if (names.isEmpty() || reportMigratedCount == 0) return "";
        int start = Math.max(0, names.size() - reportMigratedCount);
        List<String> recent = names.subList(start, names.size());
        return recent.isEmpty() ? "" : " (" + String.join(", ", recent) + ")";
    }

    private void resetReport() {
        reportGlobalStyle   = "(none)";
        reportOverrideCount = 0;
        reportMigratedCount = 0;
        reportConfigUpdates = 0;
        reportWarnings      = 0;
        reportErrors        = 0;
        reportRebuildCmd    = "(none)";
    }

    // ── ItemsAdder config ymls ──────────────────────────────────────────────

    private void writeItemsAdderConfigYmls(File configsDir, List<StyleFolder> styles) {
        configsDir.mkdirs();

        File stylesFile = new File(configsDir, "ntooltip_styles.yml");
        FileConfiguration stylesConfig = stylesFile.exists()
                ? YamlConfiguration.loadConfiguration(stylesFile)
                : new YamlConfiguration();

        stylesConfig.set("info.namespace", NAMESPACE);
        for (StyleFolder sf : styles) {
            String base = "font_images." + sf.name();
            if (!stylesConfig.contains(base)) {
                stylesConfig.set(base + ".permission",         "ntooltip.admin");
                stylesConfig.set(base + ".show_in_gui",        false);
                stylesConfig.set(base + ".suggest_in_command", false);
                stylesConfig.set(base + ".path",
                        NAMESPACE + "/tooltip/" + sf.name() + "/" + sf.bgFile().getName());
                stylesConfig.set(base + ".scale_ratio",        7);
                stylesConfig.set(base + ".y_position",         7);
            }
        }
        try { stylesConfig.save(stylesFile); }
        catch (IOException e) { warn("Failed to write ntooltip_styles.yml: " + e.getMessage()); }

        File itemFile = new File(configsDir, "ntooltip_item.yml");
        FileConfiguration itemConfig = itemFile.exists()
                ? YamlConfiguration.loadConfiguration(itemFile)
                : new YamlConfiguration();

        itemConfig.set("info.namespace", NAMESPACE);
        for (StyleFolder sf : styles) {
            String base = "items." + sf.name();
            if (!itemConfig.contains(base)) {
                itemConfig.set(base + ".display_name",        "");
                itemConfig.set(base + ".resource.generate",   false);
                itemConfig.set(base + ".resource.model_path", "minecraft:item/air");
                itemConfig.set(base + ".resource.material",   "PAPER");
                itemConfig.set(base + ".tooltip_style",
                        NAMESPACE + ":tooltip/" + sf.name() + "/" + extractTooltipBaseName(sf.bgFile().getName()));
            }
        }
        try { itemConfig.save(itemFile); }
        catch (IOException e) { warn("Failed to write ntooltip_item.yml: " + e.getMessage()); }

        log(GR + "  [IA] config ymls written." + R);
    }

    // ── File utilities ─────────────────────────────────────────────────────

    private StyleFolder findFolderByName(List<StyleFolder> folders, String name) {
        return folders.stream().filter(f -> f.name().equals(name)).findFirst().orElse(null);
    }

    private File findFileContaining(File dir, String keyword) {
        if (dir == null || !dir.exists()) return null;
        File[] files = dir.listFiles(f -> f.isFile()
                && f.getName().toLowerCase().contains(keyword.toLowerCase())
                && f.getName().toLowerCase().endsWith(".png"));
        return (files != null && files.length > 0) ? files[0] : null;
    }

    private void copyFile(File src, File dest) throws IOException {
        if (!src.exists()) return;
        dest.getParentFile().mkdirs();
        Files.copy(src.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private void silentCopy(File src, File dest) {
        try { copyFile(src, dest); }
        catch (IOException e) { warn("Could not copy: " + src.getName()); }
    }

    private void writeText(File target, String content) {
        try {
            target.getParentFile().mkdirs();
            Files.writeString(target.toPath(), content, StandardCharsets.UTF_8);
        } catch (IOException e) { warn("Could not write: " + target.getName()); }
    }

    private void deleteDir(File dir) {
        if (!dir.exists()) return;
        try {
            Files.walk(dir.toPath())
                    .sorted(java.util.Comparator.reverseOrder())
                    .map(Path::toFile)
                    .forEach(File::delete);
        } catch (IOException e) { warn("Could not delete directory: " + dir.getName()); }
    }

    private String extractTooltipBaseName(String bgFilename) {
        String name = bgFilename.toLowerCase().endsWith(".png")
                ? bgFilename.substring(0, bgFilename.length() - 4)
                : bgFilename;
        int idx = name.toLowerCase().indexOf("background");
        if (idx > 0) {
            String base = name.substring(0, idx);
            while (base.endsWith("_") || base.endsWith("-")) {
                base = base.substring(0, base.length() - 1);
            }
            return base;
        }
        return name;
    }

    private boolean isInstalled(String name) {
        return plugin.getServer().getPluginManager().getPlugin(name) != null;
    }

    private void log(String msg)  { plugin.getLogger().info(msg); }
    private void warn(String msg) { plugin.getLogger().warning("[NTooltip] " + msg); }

    private String msg(String key, String... kv) {
        String raw = plugin.getMessageManager().getRaw(key);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            raw = raw.replace("{" + kv[i] + "}", kv[i + 1]);
        }
        return raw;
    }

    private record StyleFolder(
            String name, File bgFile, File frameFile,
            Optional<File> bgMeta, Optional<File> frameMeta) {}
}
