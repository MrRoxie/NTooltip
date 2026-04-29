package com.narva.ntooltip.util;

import com.narva.ntooltip.NTooltip;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.Map;

/**
 * Manages player-facing messages with multi-language support.
 * All messages are loaded from messages/messages_{lang}.yml.
 */
public final class MessageManager {

    private static final String MESSAGES_DIR = "messages";
    private static final String FALLBACK_LANG = "en";
    private static final String MISSING_PREFIX = "&c[Missing message: ";
    private static final String MISSING_SUFFIX = "]";

    private final NTooltip plugin;
    private FileConfiguration messages;

    /**
     * Constructs a new MessageManager and loads the active language file.
     *
     * @param plugin the NTooltip plugin instance
     */
    public MessageManager(NTooltip plugin) {
        this.plugin = plugin;
        load();
    }

    /**
     * Reloads messages from disk using the current language setting in config.
     */
    public void reload() {
        load();
    }

    /**
     * Retrieves a raw message string by key, applying legacy color codes.
     * Returns a fallback string if the key is not found.
     *
     * @param key the message key (e.g., "reload-success")
     * @return the raw colored string
     */
    public String getRaw(String key) {
        String prefix = messages.getString("prefix", "&8[&bNTooltip&8] &r");
        String value = messages.getString(key);
        if (value == null) {
            return colorize(MISSING_PREFIX + key + MISSING_SUFFIX);
        }
        return colorize(prefix + value);
    }

    /**
     * Retrieves a raw message string without the plugin prefix.
     *
     * @param key the message key
     * @return the raw colored string without prefix
     */
    public String getRawNoPrefix(String key) {
        String value = messages.getString(key);
        if (value == null) {
            return colorize(MISSING_PREFIX + key + MISSING_SUFFIX);
        }
        return colorize(value);
    }

    /**
     * Retrieves a raw message string without the plugin prefix, with placeholder replacements.
     *
     * @param key          the message key
     * @param placeholders map of placeholder → replacement
     * @return the raw colored string without prefix
     */
    public String getRawNoPrefix(String key, Map<String, String> placeholders) {
        String value = messages.getString(key);
        if (value == null) {
            return colorize(MISSING_PREFIX + key + MISSING_SUFFIX);
        }
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            value = value.replace("{" + entry.getKey() + "}", entry.getValue());
        }
        return colorize(value);
    }

    /**
     * Retrieves a message as an Adventure {@link Component}.
     *
     * @param key the message key
     * @return the Adventure Component
     */
    public Component get(String key) {
        return LegacyComponentSerializer.legacyAmpersand().deserialize(getRaw(key));
    }

    /**
     * Retrieves a message with placeholder replacements as an Adventure {@link Component}.
     *
     * @param key          the message key
     * @param placeholders key-value pairs for replacement (e.g., "ms", "100")
     * @return the Adventure Component with placeholders replaced
     */
    public Component get(String key, Map<String, String> placeholders) {
        return LegacyComponentSerializer.legacyAmpersand()
                .deserialize(getRaw(key, placeholders));
    }

    /**
     * Retrieves a raw message string with placeholder replacements.
     *
     * @param key          the message key
     * @param placeholders map of placeholder names to values
     * @return the raw colored string with placeholders replaced
     */
    public String getRaw(String key, Map<String, String> placeholders) {
        String msg = getRaw(key);
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            msg = msg.replace("{" + entry.getKey() + "}", entry.getValue());
        }
        return msg;
    }

    /**
     * Translates legacy color codes (using '&') in a string.
     *
     * @param text the input text with '&' color codes
     * @return the translated string with section sign color codes
     */
    private String colorize(String text) {
        return text.replace("&", "\u00a7");
    }

    /**
     * Loads the message file for the configured language.
     * Falls back to English if the target language file is not found.
     */
    private void load() {
        String lang = plugin.getConfig().getString("language", FALLBACK_LANG);
        File msgFile = new File(plugin.getDataFolder(), MESSAGES_DIR + "/messages_" + lang + ".yml");

        if (!msgFile.exists()) {
            plugin.getLogger().warning("[NTooltip] Message file not found for language '" + lang
                    + "', falling back to English.");
            msgFile = new File(plugin.getDataFolder(), MESSAGES_DIR + "/messages_" + FALLBACK_LANG + ".yml");
        }

        if (!msgFile.exists()) {
            plugin.getLogger().severe("[NTooltip] Default English message file missing! "
                    + "Please re-install the plugin.");
            messages = new YamlConfiguration();
            return;
        }

        messages = YamlConfiguration.loadConfiguration(msgFile);

        if (plugin.getConfig().getBoolean("settings.debug", false)) {
            plugin.getLogger().info("[NTooltip] Loaded messages from: " + msgFile.getName());
        }
    }
}
