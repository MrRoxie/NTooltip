package com.narva.ntooltip.pack;

import com.narva.ntooltip.NTooltip;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * High-level facade over {@link StateManager} for querying and mutating
 * which tooltip styles are installed and in which namespace.
 *
 * <p><b>Two namespaces:</b>
 * <ul>
 *   <li><b>minecraft namespace (global layer)</b> — exactly one style at a time;
 *       changes every Minecraft tooltip globally.</li>
 *   <li><b>ntooltip namespace (override layer)</b> — any number of styles;
 *       applied per-item via {@code tooltip_style} component.</li>
 * </ul>
 *
 * <p>Persistence is fully delegated to {@link StateManager}.
 * Call {@link StateManager#save()} to flush changes to disk.
 */
public final class StyleRegistry {

    private final NTooltip plugin;
    private final StateManager stateManager;

    /**
     * Constructs a StyleRegistry backed by the given StateManager.
     *
     * @param plugin        the NTooltip plugin instance
     * @param stateManager  the state manager (already loaded)
     */
    public StyleRegistry(NTooltip plugin, StateManager stateManager) {
        this.plugin = plugin;
        this.stateManager = stateManager;
    }

    // ── Global style ───────────────────────────────────────────────────────

    /**
     * @return the name of the style currently deployed to the minecraft namespace,
     *         or empty string if none is set
     */
    public String getDefaultStyle() {
        return stateManager.getActiveGlobalStyle();
    }

    /**
     * Sets the active global style name in state. Does not write files to disk —
     * that is {@link PackGenerator}'s responsibility.
     *
     * @param name new global style name, or null/empty to clear
     */
    public void setDefaultStyle(String name) {
        stateManager.setActiveGlobalStyle(name);
    }

    /** @return true if the given style name is currently the global (minecraft namespace) style */
    public boolean isGlobalStyle(String name) {
        if (name == null || name.isEmpty()) return false;
        return name.equals(stateManager.getActiveGlobalStyle());
    }

    // ── Override styles ────────────────────────────────────────────────────

    /** @return an unmodifiable list of all installed override style names */
    public List<String> getOverrideStyles() {
        return stateManager.getInstalledOverrides();
    }

    /** @return true if the given name is a registered override style */
    public boolean isOverrideStyle(String name) {
        return stateManager.getInstalledOverrides().contains(name);
    }

    /**
     * Registers a style in the override (ntooltip) namespace.
     * If the style was previously the global, it is removed from that role first.
     *
     * @param name the style folder name
     */
    public void registerOverride(String name) {
        if (isGlobalStyle(name)) {
            stateManager.setActiveGlobalStyle("");
        }
        stateManager.addInstalledOverride(name);
    }

    /** Removes an override style from the registry. */
    public void unregisterOverride(String name) {
        stateManager.removeInstalledOverride(name);
    }

    /**
     * Migrates a style from the global (minecraft) namespace to the override
     * (ntooltip) namespace. Records the migration in {@code migrated_globals}.
     *
     * @param name the style name to migrate
     */
    public void migrateGlobalToOverride(String name) {
        if (name == null || name.isEmpty()) return;
        stateManager.addInstalledOverride(name);
        stateManager.addMigratedGlobal(name);
        plugin.debugLog("[StyleRegistry] Migrated '" + name + "' from global → override namespace.");
    }

    // ── Combined queries ───────────────────────────────────────────────────

    /**
     * @return all known style names: the global style (if set) plus all override styles,
     *         in a new unmodifiable list
     */
    public List<String> getAllStyles() {
        List<String> all = new ArrayList<>(stateManager.getInstalledOverrides());
        String global = stateManager.getActiveGlobalStyle();
        if (!global.isEmpty() && !all.contains(global)) all.add(0, global);
        return Collections.unmodifiableList(all);
    }

    /** @return true if no styles are registered */
    public boolean isEmpty() {
        return stateManager.getActiveGlobalStyle().isEmpty()
                && stateManager.getInstalledOverrides().isEmpty();
    }

    // ── Source file helpers ────────────────────────────────────────────────

    /**
     * @return the original background file name for the current global style,
     *         or null if not recorded
     */
    public String getGlobalBackgroundFile() {
        return stateManager.getGlobalSourceFiles().get("background");
    }

    /**
     * @return the original frame file name for the current global style,
     *         or null if not recorded
     */
    public String getGlobalFrameFile() {
        return stateManager.getGlobalSourceFiles().get("frame");
    }
}
