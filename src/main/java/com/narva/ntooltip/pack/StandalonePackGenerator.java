package com.narva.ntooltip.pack;

import com.narva.ntooltip.NTooltip;
import com.narva.ntooltip.util.MessageManager;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Generates a standalone resource pack ZIP when no custom-item plugin is installed.
 *
 * <h3>ZIP structure</h3>
 * <ul>
 *   <li>{@code pack.mcmeta}</li>
 *   <li>{@code assets/minecraft/textures/gui/sprites/tooltip/background.png} — global style</li>
 *   <li>{@code assets/minecraft/textures/gui/sprites/tooltip/frame.png}</li>
 *   <li>{@code assets/minecraft/textures/gui/sprites/{style}/background.png} — per-style overrides</li>
 *   <li>{@code assets/minecraft/textures/gui/sprites/{style}/frame.png}</li>
 * </ul>
 *
 * <h3>tooltips.yml</h3>
 * Override styles are written as: {@code {style}: "minecraft:{style}"}
 * so that {@code tooltip_style = minecraft:{style}} resolves to sprites
 * {@code minecraft:{style}/background} and {@code minecraft:{style}/frame}.
 * Global style is NOT written to tooltips.yml — the minecraft namespace files handle it globally.
 *
 * <h3>Sprite resolution</h3>
 * Minecraft 1.21.2+ resolves {@code tooltip_style = minecraft:gold} to:
 * <ul>
 *   <li>Background sprite: {@code minecraft:gold/background}</li>
 *   <li>Frame sprite:      {@code minecraft:gold/frame}</li>
 * </ul>
 * Files at {@code assets/minecraft/textures/gui/sprites/gold/background.png}
 * and {@code .../gold/frame.png} satisfy this lookup via the vanilla GUI atlas.
 */
public final class StandalonePackGenerator {

    private static final String MCMETA_EXT    = ".mcmeta";
    private static final String OUTPUT_DIR    = "output";
    private static final String GLOBAL_DIR    = "textures/global";
    private static final String OVERRIDES_DIR = "textures/overrides";

    private final NTooltip plugin;
    private final StateManager stateManager;

    // ── Report counters ────────────────────────────────────────────────────
    private String reportGlobalStyle   = "(none)";
    private int    reportOverrideCount = 0;
    private int    reportConfigUpdates = 0;
    private int    reportWarnings      = 0;
    private int    reportErrors        = 0;

    public StandalonePackGenerator(NTooltip plugin, StateManager stateManager) {
        this.plugin       = plugin;
        this.stateManager = stateManager;
    }

    // ── Entry point ────────────────────────────────────────────────────────

    public void generate(CommandSender sender) {
        reportGlobalStyle   = "(none)";
        reportOverrideCount = 0;
        reportConfigUpdates = 0;
        reportWarnings      = 0;
        reportErrors        = 0;

        sender.sendMessage(msg("standalone-generate-start"));

        // 1. global/ folder is required
        File globalDir = new File(plugin.getDataFolder(), GLOBAL_DIR);
        globalDir.mkdirs();

        if (!hasTextureFiles(globalDir)) {
            sender.sendMessage(msg("standalone-no-global"));
            sender.sendMessage(msg("standalone-no-global-hint"));
            return;
        }

        StyleFolder globalFolder = scanGlobalFolder(globalDir, sender);
        if (globalFolder == null) return;

        // 2. overrides/ folder is optional
        File overridesDir = new File(plugin.getDataFolder(), OVERRIDES_DIR);
        overridesDir.mkdirs();

        File[] bareFiles = overridesDir.listFiles(f -> f.isFile() && !f.getName().equals("README.txt"));
        if (bareFiles != null && bareFiles.length > 0) {
            sender.sendMessage(msg("pack-overrides-bare-1"));
            sender.sendMessage(msg("pack-overrides-bare-2"));
            sender.sendMessage(msg("pack-overrides-bare-3"));
            sender.sendMessage(msg("pack-generate-cancelled"));
            reportErrors++;
            return;
        }

        List<StyleFolder> overrideFolders = scanOverrideFolders(overridesDir, sender);

        // 3. Determine global style name
        String configDefault = plugin.getConfigManager().getDefaultStyle().trim();
        String derivedName   = deriveStyleName(globalFolder.bgFile().getName());
        String globalName    = configDefault.isEmpty() ? derivedName : configDefault;
        globalFolder = new StyleFolder(globalName, globalFolder.bgFile(), globalFolder.frameFile(),
                globalFolder.bgMeta(), globalFolder.frameMeta());
        reportGlobalStyle = globalName;

        // 4. Build ZIP
        String filename = plugin.getConfig().getString("standalone.output-filename", "NTooltip-ResourcePack.zip");
        int packFormat  = plugin.getConfig().getInt("standalone.pack-format", 46);
        String packDesc = plugin.getConfig().getString("standalone.pack-description",
                "NTooltip Resource Pack — by Narva Development");

        File outputDir = new File(plugin.getDataFolder(), OUTPUT_DIR);
        outputDir.mkdirs();
        File zipFile = new File(outputDir, filename);

        if (!buildZip(zipFile, globalFolder, overrideFolders, packFormat, packDesc, sender)) return;

        // 5. Update tooltips.yml for override styles
        updateTooltipsYml(overrideFolders);

        // 6. Update state
        stateManager.setInstallTarget("Standalone");
        stateManager.setGlobalEnabled(plugin.getConfigManager().isGlobalEnabled());
        stateManager.setActiveGlobalStyle(globalName);
        stateManager.setGlobalSourceFiles(
                globalFolder.bgFile().getName(),
                globalFolder.bgMeta().map(File::getName).orElse(null),
                globalFolder.frameFile().getName(),
                globalFolder.frameMeta().map(File::getName).orElse(null));
        for (StyleFolder sf : overrideFolders) {
            stateManager.setOverrideDetail(sf.name(), sf.bgFile().getName(),
                    sf.frameFile().getName(), "Standalone");
        }
        stateManager.updateLastGenerate();
        stateManager.save();

        // 7. Update config.yml default-style
        plugin.reloadConfig();
        plugin.getConfig().set("global-tooltip.default-style", globalName);
        plugin.saveConfig();
        reportConfigUpdates++;

        // 8. Clean source folders
        cleanSourceFolder(globalDir);
        for (StyleFolder sf : overrideFolders) {
            deleteDir(new File(overridesDir, sf.name()));
        }

        // 9. Sync plugin internals
        plugin.reloadInternals();

        // 10. Print report
        printReport(sender, filename, globalName, overrideFolders);
    }

    // ── ZIP builder ────────────────────────────────────────────────────────

    private boolean buildZip(File zipFile, StyleFolder globalFolder,
                              List<StyleFolder> overrideFolders,
                              int packFormat, String packDesc,
                              CommandSender sender) {
        String mcmeta = "{\n  \"pack\": {\n"
                + "    \"pack_format\": " + packFormat + ",\n"
                + "    \"description\": \"" + packDesc + "\"\n"
                + "  }\n}\n";

        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            // pack.mcmeta
            putZipText(zos, "pack.mcmeta", mcmeta);

            // Global style → minecraft namespace (applies to ALL tooltips)
            // Sprites: minecraft:tooltip/background  and  minecraft:tooltip/frame
            String mcBase = "assets/minecraft/textures/gui/sprites/tooltip/";
            addFileToZip(zos, globalFolder.bgFile(),    mcBase + "background.png");
            addFileToZip(zos, globalFolder.frameFile(), mcBase + "frame.png");
            globalFolder.bgMeta().ifPresent(f    -> silentAddZip(zos, f, mcBase + "background.png" + MCMETA_EXT));
            globalFolder.frameMeta().ifPresent(f -> silentAddZip(zos, f, mcBase + "frame.png"      + MCMETA_EXT));

            // Override styles → minecraft namespace  (tooltip_style = minecraft:{name})
            // Minecraft resolves minecraft:{name} to sprites:
            //   minecraft:{name}/background  →  assets/minecraft/textures/gui/sprites/{name}/background.png
            //   minecraft:{name}/frame       →  assets/minecraft/textures/gui/sprites/{name}/frame.png
            if (!overrideFolders.isEmpty()) {
                String ovSpriteBase = "assets/minecraft/textures/gui/sprites/";
                for (StyleFolder sf : overrideFolders) {
                    String sfBase = ovSpriteBase + sf.name() + "/";
                    addFileToZip(zos, sf.bgFile(),    sfBase + "background.png");
                    addFileToZip(zos, sf.frameFile(), sfBase + "frame.png");
                    sf.bgMeta().ifPresent(f    -> silentAddZip(zos, f, sfBase + "background.png" + MCMETA_EXT));
                    sf.frameMeta().ifPresent(f -> silentAddZip(zos, f, sfBase + "frame.png"      + MCMETA_EXT));
                    stateManager.addInstalledOverride(sf.name());
                    reportOverrideCount++;
                    log("  [ZIP] override → " + sf.name() + " (background + frame)");
                }
            }

            return true;
        } catch (IOException e) {
            sender.sendMessage(msg("pack-install-error", "error", e.getMessage()));
            warn("Failed to write standalone ZIP: " + e.getMessage());
            reportErrors++;
            return false;
        }
    }

    // ── tooltips.yml ───────────────────────────────────────────────────────

    /**
     * Writes override-style entries as {@code {style}: "minecraft:{style}"}.
     *
     * <p>Rationale: {@code tooltip_style = minecraft:{style}} causes Minecraft to look up
     * sprites {@code minecraft:{style}/background} and {@code minecraft:{style}/frame},
     * which correspond to the files written by {@link #buildZip} at
     * {@code assets/minecraft/textures/gui/sprites/{style}/background.png} etc.
     *
     * <p>Global style is intentionally NOT written — minecraft namespace files handle it globally.
     */
    private void updateTooltipsYml(List<StyleFolder> overrideFolders) {
        if (overrideFolders.isEmpty()) return;

        File tooltipsFile = new File(plugin.getDataFolder(), "tooltips.yml");
        FileConfiguration config = tooltipsFile.exists()
                ? YamlConfiguration.loadConfiguration(tooltipsFile)
                : new YamlConfiguration();

        boolean changed = false;
        for (StyleFolder sf : overrideFolders) {
            String key   = "tooltips." + sf.name();
            // tooltip_style = minecraft:{name}  →  sprites minecraft:{name}/background + minecraft:{name}/frame
            String value = "minecraft:" + sf.name();
            if (!value.equals(config.getString(key))) {
                config.set(key, value);
                plugin.debugLog("[Standalone] tooltips.yml: " + sf.name() + " → " + value);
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

    // ── Scanning ───────────────────────────────────────────────────────────

    private boolean hasTextureFiles(File dir) {
        File[] pngs = dir.listFiles(f -> f.isFile() && f.getName().toLowerCase().endsWith(".png"));
        return pngs != null && pngs.length > 0;
    }

    private StyleFolder scanGlobalFolder(File globalDir, CommandSender sender) {
        File[] pngs = globalDir.listFiles(f -> f.isFile()
                && f.getName().toLowerCase().endsWith(".png")
                && !f.getName().equalsIgnoreCase("README.txt"));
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

        if (bgFile == null)    { sender.sendMessage(msg("pack-global-no-bg"));    reportErrors++; return null; }
        if (frameFile == null) { sender.sendMessage(msg("pack-global-no-frame")); reportErrors++; return null; }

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
            if (!name.matches("[a-z0-9_\\-]+")) {
                sender.sendMessage(msg("pack-invalid-style", "name", name));
                reportWarnings++;
                continue;
            }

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
            if (bgCandidates.isEmpty())    { sender.sendMessage(msg("pack-missing-bg",    "name", name)); reportWarnings++; continue; }
            if (frameCandidates.isEmpty()) { sender.sendMessage(msg("pack-missing-frame", "name", name)); reportWarnings++; continue; }

            File bgFile    = bgCandidates.get(0);
            File frameFile = frameCandidates.get(0);
            File bgMeta    = new File(dir, bgFile.getName()    + MCMETA_EXT);
            File frameMeta = new File(dir, frameFile.getName() + MCMETA_EXT);
            result.add(new StyleFolder(name, bgFile, frameFile,
                    bgMeta.exists()    ? Optional.of(bgMeta)    : Optional.empty(),
                    frameMeta.exists() ? Optional.of(frameMeta) : Optional.empty()));
            plugin.debugLog("[Standalone] Found override style: " + name);
        }
        return result;
    }

    // ── Report ─────────────────────────────────────────────────────────────

    private void printReport(CommandSender sender, String filename,
                              String globalName, List<StyleFolder> overrides) {
        MessageManager mm = plugin.getMessageManager();
        String SEP = "§6§l" + "▬".repeat(36);

        sender.sendMessage(SEP);
        sender.sendMessage("§6§l ✦ §r§f§lNTooltip §8| §e§l" + mm.getRawNoPrefix("report-title") + " §6§l✦");
        sender.sendMessage(SEP);
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-global-style"),
                "§f" + globalName));
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-override-styles"),
                "§f" + reportOverrideCount + overrideNames(overrides)));
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-config-updates"),
                "§f" + reportConfigUpdates));
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-warnings"),
                (reportWarnings > 0 ? "§e§l" : "§f") + reportWarnings));
        sender.sendMessage(row("§e", mm.getRawNoPrefix("report-errors"),
                (reportErrors   > 0 ? "§c§l" : "§a") + reportErrors));
        sender.sendMessage(SEP);
        sender.sendMessage(msg("standalone-generate-success"));
        sender.sendMessage(msg("standalone-generate-file", "filename", filename));
        sender.sendMessage(msg("standalone-generate-hint1"));
        sender.sendMessage(msg("standalone-generate-hint2"));
        sender.sendMessage(SEP);

        // Console output
        String cSep = "══════════════════════════════════════";
        log(cSep);
        log("  NTooltip — Standalone Pack Generated");
        log(cSep);
        log(padLog(" Global style",    globalName));
        log(padLog(" Override styles", reportOverrideCount + overrideNamesPlain(overrides)));
        log(padLog(" Config updates",  String.valueOf(reportConfigUpdates)));
        log(padLog(" Warnings",        String.valueOf(reportWarnings)));
        log(padLog(" Errors",          String.valueOf(reportErrors)));
        log(padLog(" File",            "plugins/NTooltip/" + OUTPUT_DIR + "/" + filename));
        log(cSep);
        log("  Next steps:");
        log("  1. Upload the ZIP to a public host (e.g. mc-packs.net)");
        log("  2. Add to server.properties:");
        log("     resource-pack=https://your-host.com/" + filename);
        log("  3. Restart your server");
        log(cSep);
    }

    private String row(String labelColor, String label, String value) {
        int dots = Math.max(3, 28 - label.length());
        return " " + labelColor + label + " §8" + ".".repeat(dots) + " " + value + "§r";
    }

    private String padLog(String label, Object value) {
        int dots = Math.max(3, 34 - label.length());
        return label + " " + ".".repeat(dots) + " " + value;
    }

    private String overrideNames(List<StyleFolder> overrides) {
        if (overrides.isEmpty()) return " §7(none)";
        List<String> names = overrides.stream().map(StyleFolder::name).toList();
        return " §7(" + String.join("§7, §f", names) + "§7)";
    }

    private String overrideNamesPlain(List<StyleFolder> overrides) {
        if (overrides.isEmpty()) return " (none)";
        List<String> names = overrides.stream().map(StyleFolder::name).toList();
        return " (" + String.join(", ", names) + ")";
    }

    // ── Utilities ──────────────────────────────────────────────────────────

    private String deriveStyleName(String bgFilename) {
        String name = bgFilename.toLowerCase().endsWith(".png")
                ? bgFilename.substring(0, bgFilename.length() - 4)
                : bgFilename;
        int idx = name.toLowerCase().indexOf("background");
        if (idx > 0) {
            String base = name.substring(0, idx);
            while (base.endsWith("_") || base.endsWith("-")) base = base.substring(0, base.length() - 1);
            return base.isEmpty() ? "default" : base;
        }
        return name.isEmpty() ? "default" : name;
    }

    private void cleanSourceFolder(File dir) {
        File[] files = dir.listFiles(f -> f.isFile() && !f.getName().equals("README.txt"));
        if (files != null) { for (File f : files) f.delete(); }
    }

    private void deleteDir(File dir) {
        if (!dir.exists()) return;
        try {
            Files.walk(dir.toPath())
                    .sorted(Comparator.reverseOrder())
                    .map(java.nio.file.Path::toFile)
                    .forEach(File::delete);
        } catch (IOException e) { warn("Could not delete directory: " + dir.getName()); }
    }

    private void prependHeader(File file, String header) throws IOException {
        String existing = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        if (!existing.startsWith(header.trim())) {
            Files.writeString(file.toPath(), header + existing, StandardCharsets.UTF_8);
        }
    }

    private void putZipText(ZipOutputStream zos, String entry, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(entry));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private void addFileToZip(ZipOutputStream zos, File src, String entry) throws IOException {
        if (src == null || !src.exists()) return;
        zos.putNextEntry(new ZipEntry(entry));
        try (FileInputStream fis = new FileInputStream(src)) { fis.transferTo(zos); }
        zos.closeEntry();
    }

    private void silentAddZip(ZipOutputStream zos, File src, String entry) {
        try { addFileToZip(zos, src, entry); }
        catch (IOException e) { warn("Could not add to ZIP: " + entry); }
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
