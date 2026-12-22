package io.github.stumper66.armorplaceholders;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class Commands implements CommandExecutor, TabCompleter {
    private static final List<String> SUBCOMMANDS = List.of("info", "calculate", "reload");

    public Commands(final @NotNull ArmorPlaceholders main) {
        this.main = main;
    }

    private final ArmorPlaceholders main;

    @Override
    public boolean onCommand(
            final @NotNull CommandSender sender,
            final @NotNull Command command,
            final @NotNull String label,
            final @NotNull String[] args
    ) {
        if (args.length == 0) return false;

        if ("info".equalsIgnoreCase(args[0])) {
            showInfo(sender);
        } else if ("calculate".equalsIgnoreCase(args[0])) {
            doCalculate(sender, args);
        } else if ("reload".equalsIgnoreCase(args[0])) {
            if (!hasPermissions(sender, "reload")) return true;
            ConfigLoader.loadConfig();
            main.showConfigInfo();
            sender.sendMessage(Utils.colorize("&aArmorPlaceholders reload complete."));
        } else {
            return false;
        }

        return true;
    }

    private boolean hasPermissions(final @NotNull CommandSender sender, final @Nullable String perm) {
        if (sender.hasPermission("armorplaceholders" + (perm == null ? "" : "." + perm))) {
            return true;
        }
        sender.sendMessage(Utils.colorize("&cYou don't have permissions for this command."));
        return false;
    }

    private void doCalculate(final @NotNull CommandSender sender, final @NotNull String[] args) {
        if (!hasPermissions(sender, "calculate")) return;

        if (args.length < 2 && !(sender instanceof Player)) {
            sender.sendMessage("Must specify a player name");
            return;
        }

        final Player player;
        if (args.length >= 2) {
            player = Bukkit.getPlayer(args[1]);
            if (player == null) {
                sender.sendMessage(Utils.colorize("&cThe selected player either doesn't exist or is offline."));
                return;
            }
        } else {
            player = (Player) sender;
        }

        final CalculateResult result = main.calculator.calculatePlayerNumber(player, true);
        sender.sendMessage(Utils.colorize("\n" + result.info));
    }

    private void showInfo(final @NotNull CommandSender sender) {
        if (!hasPermissions(sender, "info")) return;

        final String msg = "&9&lArmorPlaceholders " + main.getPluginMeta().getVersion() + "&r\n" +
                "&l-----------------------------\n" +
                "Plugin created by &9&oStumper66\n" +
                "&7Contributors: &9&oUltimaOath";

        sender.sendMessage(Utils.colorize(msg));
    }

    @Override
    public @Nullable List<String> onTabComplete(
            final @NotNull CommandSender sender,
            final @NotNull Command command,
            final @NotNull String label,
            final @NotNull String[] args
    ) {
        if (!sender.hasPermission("armorplaceholders")) return List.of();

        if (args.length <= 1) {
            final String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            return SUBCOMMANDS.stream()
                    .filter(s -> s.startsWith(prefix))
                    .toList();
        } else if (args.length == 2 && "calculate".equalsIgnoreCase(args[0]) && sender.hasPermission("armorplaceholders.calculate")) {
            final String prefix = args[1].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .sorted(Comparator.naturalOrder())
                    .toList();
        }

        return List.of();
    }
}
