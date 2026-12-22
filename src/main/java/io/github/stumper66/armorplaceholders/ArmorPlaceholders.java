package io.github.stumper66.armorplaceholders;

import org.bukkit.command.PluginCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

public class ArmorPlaceholders extends JavaPlugin implements Listener {
    public ArmorPlaceholders() {
        instance = this;
    }

    private static ArmorPlaceholders instance;
    Calculator calculator;

    @Override
    public void onEnable() {
        calculator = new Calculator();
        registerCommands();
        ConfigLoader.loadConfig();
        showConfigInfo();
        getServer().getPluginManager().registerEvents(this, this);
        new PAPIIntegration().register();
        Utils.getLogger().info("ArmorPlaceholders finished startup");
    }

    private void registerCommands() {
        final PluginCommand cmd = getCommand("armorplaceholders");
        if (cmd == null) {
            Utils.getLogger().warning("Command /armorplaceholders is unavailable, is it not registered in plugin.yml?");
        } else {
            final Commands executor = new Commands(this);
            cmd.setExecutor(executor);
            cmd.setTabCompleter(executor);
        }
    }

    void showConfigInfo() {
        final Calculator.ConfigSnapshot snap = calculator.getSnapshot();
        Utils.getLogger().info(String.format(
                "materials defined: %d, enchantments defined: %d, cache TTL: %dms",
                snap.itemsMap().size(), snap.enchantmentsMap().size(), snap.miscOptions().cacheTtlMs
        ));
    }

    @EventHandler
    public void onPlayerQuit(final PlayerQuitEvent event) {
        if (calculator != null) {
            calculator.invalidatePlayer(event.getPlayer().getUniqueId());
        }
    }

    @Override
    public void onDisable() {
        if (calculator != null) {
            calculator.clearCache();
        }
    }

    public static ArmorPlaceholders getInstance() {
        return instance;
    }
}
