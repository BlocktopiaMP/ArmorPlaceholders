package io.github.stumper66.armorplaceholders;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;

import java.util.logging.Logger;

public class Utils {
    private static final LegacyComponentSerializer LEGACY_AMPERSAND = LegacyComponentSerializer.legacyAmpersand();

    public static @NotNull Logger getLogger() {
        final ArmorPlaceholders plugin = ArmorPlaceholders.getInstance();
        return plugin != null ? plugin.getLogger() : Bukkit.getLogger();
    }

    public static @NotNull Component colorize(final @NotNull String msg) {
        return LEGACY_AMPERSAND.deserialize(msg);
    }

    public static double roundToTwo(final double amount) {
        return Math.round(amount * 100.0) / 100.0;
    }

    public static @NotNull String capitalize(@NotNull final String str) {
        final int len = str.length();
        if (len == 0) return "";

        final StringBuilder builder = new StringBuilder(len);
        boolean capitalizeNext = true;
        for (int i = 0; i < len; i++) {
            final char c = str.charAt(i);
            if (c == ' ' || c == '_') {
                builder.append(' ');
                capitalizeNext = true;
            } else if (capitalizeNext) {
                builder.append(Character.toUpperCase(c));
                capitalizeNext = false;
            } else {
                builder.append(Character.toLowerCase(c));
            }
        }
        return builder.toString();
    }
}
