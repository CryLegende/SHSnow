package org.Cry_Legende.sHSnow;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class SHSnow extends JavaPlugin {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    // The worlds are the server's own list: the example worlds of the jar are never added to it
    private static final String[] CONTENTS = {"worlds"};

    private final RoofCache roofs = new RoofCache();
    // Set on players who turned the snow off; saved with their player data
    private NamespacedKey hiddenKey;
    private FileConfiguration messages;
    private BukkitTask task;

    @Override
    public void onEnable() {
        hiddenKey = new NamespacedKey(this, "hidden");
        // At startup there is nothing to keep: a broken file falls back to the values of the jar
        load(readOrJar("config.yml", CONTENTS), readOrJar("messages.yml"));
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            event.registrar().register(SnowCommand.player(this), text("command-description-snow"), List.of());
            event.registrar().register(SnowCommand.admin(this), text("command-description-shsnow"), List.of());
        });
    }

    /**
     * Rereads config.yml and messages.yml, adding the options of the jar they lack. Both are parsed first and nothing
     * is applied unless both are valid, so a broken file leaves the running configuration untouched.
     */
    void reload() throws ReloadException {
        FileConfiguration config = parse("config.yml", CONTENTS);
        FileConfiguration texts = parse("messages.yml");
        load(config, texts);
    }

    private FileConfiguration parse(String name, String... contents) throws ReloadException {
        try {
            return FichierConfig.charger(this, name, contents);
        } catch (IOException | InvalidConfigurationException e) {
            // FichierConfig puts the file name in front of the YAML error: keep the error itself
            Throwable error = e instanceof InvalidConfigurationException && e.getCause() != null ? e.getCause() : e;
            String detail = error.getMessage() == null ? error.toString() : error.getMessage().lines().findFirst().orElse("");
            throw new ReloadException(name, detail, e);
        }
    }

    private FileConfiguration readOrJar(String name, String... contents) {
        try {
            return parse(name, contents);
        } catch (ReloadException e) {
            getLogger().severe(e.getMessage() + " (the values of the jar are used)");
            YamlConfiguration empty = new YamlConfiguration();
            InputStream defaults = getResource(name);
            if (defaults != null) {
                empty.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(defaults, StandardCharsets.UTF_8)));
            }
            return empty;
        }
    }

    /** A configuration file that cannot be read. */
    static final class ReloadException extends Exception {

        final String file;
        final String detail;

        ReloadException(String file, String detail, Throwable cause) {
            super(file + ": " + detail, cause);
            this.file = file;
            this.detail = detail;
        }
    }

    private void load(FileConfiguration config, FileConfiguration texts) {
        messages = texts;
        SnowSettings settings = SnowSettings.load(config, getLogger());
        roofs.configure(settings.ignoredRoofBlocks(), settings.roofCacheTicks());
        if (task != null) {
            task.cancel();
        }
        task = getServer().getScheduler().runTaskTimer(this, new SnowTask(this, settings, roofs),
            settings.intervalTicks(), settings.intervalTicks());
    }

    boolean isHidden(Player player) {
        return player.getPersistentDataContainer().has(hiddenKey);
    }

    /** Flips the player's choice and returns true when the snow is now hidden for them. */
    boolean toggle(Player player) {
        PersistentDataContainer data = player.getPersistentDataContainer();
        if (data.has(hiddenKey)) {
            data.remove(hiddenKey);
            return false;
        }
        data.set(hiddenKey, PersistentDataType.BOOLEAN, true);
        return true;
    }

    // An empty message in messages.yml sends nothing; each pair of values replaces a {name} with its value
    void send(CommandSender sender, String path, String... pairs) {
        String text = messages.getString(path);
        if (text != null && !text.isBlank()) {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                text = text.replace("{" + pairs[i] + "}", pairs[i + 1]);
            }
            sender.sendMessage(LEGACY.deserialize(text));
        }
    }

    /** Raw text of messages.yml (colour codes untouched), or an empty string. */
    String text(String path) {
        String text = messages.getString(path);
        return text == null ? "" : text;
    }
}
