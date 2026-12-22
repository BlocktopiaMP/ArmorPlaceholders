package io.github.stumper66.armorplaceholders;

import io.github.stumper66.armorplaceholders.definitions.EnchantmentInfo;
import io.github.stumper66.armorplaceholders.definitions.ItemInfo;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemorySection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class ConfigLoader {
    static void loadConfig() {
        final ArmorPlaceholders main = ArmorPlaceholders.getInstance();
        final File file = new File(main.getDataFolder(), "config.yml");

        if (!file.exists()) {
            main.saveResource(file.getName(), false);
        }

        final YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        cfg.options().copyDefaults(true);
        parseConfig(cfg);
    }

    private static void parseConfig(final @NotNull YamlConfiguration cfg) {
        final MiscOptions opts = new MiscOptions();
        opts.itemDefaultValue = (float) cfg.getDouble("item-default-value", 1.0);
        opts.finalScale = (float) cfg.getDouble("final-scale", 1.0);
        opts.enchantmentDefaultValue = (float) cfg.getDouble("enchantment-default-value", 1.0);
        opts.enchantmentLevelScale = (float) cfg.getDouble("enchantment-level-scale", 1.0);
        opts.useItemDamageScale = cfg.getBoolean("use-item-damage-scale", true);
        opts.checkMainHand = cfg.getBoolean("check-main-hand", true);
        opts.checkOffHand = cfg.getBoolean("check-offhand-hand", true);
        opts.checkArmor = cfg.getBoolean("check-armor", true);
        opts.checkAttributes = cfg.getBoolean("check-attributes", false);
        opts.onlyIncludeDefinedItems = cfg.getBoolean("only-include-defined-items", true);
        opts.applyDamageScaleToEnchantments = cfg.getBoolean("apply-damage-scale-to-enchantments", true);
        opts.cacheTtlMs = Math.max(0L, cfg.getLong("cache-ttl-ms", 1000L));

        final double temp = cfg.getDouble("final-score-cap", Double.MIN_VALUE);
        opts.finalScoreCap = temp > Double.MIN_VALUE ? (float) temp : null;

        opts.attributes.clear();
        opts.attributes.putAll(parseAttributes(cfg));

        final Map<Enchantment, EnchantmentInfo> enchantmentsMap = parseEnchantments(cfg);
        final EnumMap<Material, ItemInfo> itemsMap = parseMaterials(cfg);

        final ArmorPlaceholders main = ArmorPlaceholders.getInstance();
        main.calculator.updateConfig(opts, itemsMap, enchantmentsMap);
    }

    private static @NotNull Map<Attribute, Float> parseAttributes(final @NotNull YamlConfiguration cfg) {
        final Map<Attribute, Float> result = new HashMap<>();
        final ConfigurationSection cs = cfg.getConfigurationSection("attributes");
        if (cs == null) return result;

        final Registry<Attribute> attrRegistry = RegistryAccess.registryAccess().getRegistry(RegistryKey.ATTRIBUTE);

        for (final String rawKey : cs.getKeys(false)) {
            final double value = cs.getDouble(rawKey, Double.MIN_VALUE);
            if (value == Double.MIN_VALUE) continue;

            String normalized = rawKey.toLowerCase(Locale.ROOT);
            if (normalized.startsWith("generic_")) {
                normalized = normalized.substring("generic_".length());
            }

            final Attribute attr = attrRegistry.get(NamespacedKey.minecraft(normalized));
            if (attr == null) {
                Utils.getLogger().warning("Invalid attribute: " + rawKey);
                continue;
            }
            result.put(attr, (float) value);
        }

        return result;
    }

    private static @NotNull Map<Enchantment, EnchantmentInfo> parseEnchantments(final @NotNull YamlConfiguration cfg) {
        final Map<Enchantment, EnchantmentInfo> enchantmentsMap = new HashMap<>();
        final ConfigurationSection cs = cfg.getConfigurationSection("enchantments");
        if (cs == null) return enchantmentsMap;

        final Registry<Enchantment> enchRegistry = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);

        for (final String enchantmentName : cs.getKeys(false)) {
            final Object keys = cs.get(enchantmentName);
            final EnchantmentInfo ei = new EnchantmentInfo();
            double levelScale = cs.getDouble("enchantment-level-scale", Double.MIN_VALUE);
            double value;

            if (keys instanceof MemorySection ms) {
                levelScale = ms.getDouble("scale", levelScale);
                final Object valueSectionObj = ms.get("value");
                value = ms.getDouble("value", Double.MIN_VALUE);

                if (valueSectionObj instanceof MemorySection valueSection) {
                    for (final String key : valueSection.getKeys(false)) {
                        final int keyInt;
                        try {
                            keyInt = Integer.parseInt(key);
                        } catch (NumberFormatException ignored) {
                            Utils.getLogger().info(String.format("Invalid level %s for %s", key, enchantmentName));
                            continue;
                        }
                        final double tempD = valueSection.getDouble(key, Double.MIN_VALUE);
                        if (tempD == Double.MIN_VALUE) {
                            Utils.getLogger().info(String.format("No level assignment for %s:%s", enchantmentName, key));
                            continue;
                        }
                        ei.levelAssignments.put(keyInt, tempD);
                    }
                } else {
                    for (final String enchantLevelStr : ms.getKeys(false)) {
                        if ("value".equalsIgnoreCase(enchantLevelStr)) {
                            value = ms.getDouble(enchantLevelStr);
                        } else if ("scale".equalsIgnoreCase(enchantLevelStr)) {
                            levelScale = ms.getDouble(enchantLevelStr);
                        } else if (enchantLevelStr.length() < 4) {
                            final int enchantLevel;
                            try {
                                enchantLevel = Integer.parseInt(enchantLevelStr);
                            } catch (NumberFormatException ignored) {
                                continue;
                            }
                            final double tempD = ms.getDouble(enchantLevelStr, Double.MIN_VALUE);
                            if (tempD > Double.MIN_VALUE) {
                                ei.levelAssignments.put(enchantLevel, tempD);
                            }
                        }
                    }
                }
            } else {
                value = cs.getDouble(enchantmentName, Double.MIN_VALUE);
                if (value == Double.MIN_VALUE) continue;
            }

            String normalized = enchantmentName.toLowerCase(Locale.ROOT);
            if ("sweeping".equals(normalized)) {
                normalized = "sweeping_edge";
            }

            ei.enchantment = enchRegistry.get(NamespacedKey.minecraft(normalized));
            if (ei.enchantment == null) {
                Utils.getLogger().warning("Invalid enchantment: " + enchantmentName);
                continue;
            }

            ei.value = (float) value;
            if (levelScale > Double.MIN_VALUE) {
                ei.levelScale = (float) levelScale;
            }
            enchantmentsMap.put(ei.enchantment, ei);
        }

        return enchantmentsMap;
    }

    private static @NotNull EnumMap<Material, ItemInfo> parseMaterials(final @Nullable ConfigurationSection cfg) {
        final EnumMap<Material, ItemInfo> itemsMap = new EnumMap<>(Material.class);
        if (cfg == null) return itemsMap;
        final ConfigurationSection cs = cfg.getConfigurationSection("materials");
        if (cs == null) return itemsMap;

        for (final String materialName : cs.getKeys(false)) {
            final double value = cs.getDouble(materialName, Double.MIN_VALUE);
            if (value == Double.MIN_VALUE) continue;

            final Material material = Material.matchMaterial(materialName);
            if (material == null) {
                Utils.getLogger().warning("Invalid material: " + materialName);
                continue;
            }

            final ItemInfo itemInfo = new ItemInfo();
            itemInfo.material = material;
            itemInfo.value = (float) value;
            itemsMap.put(material, itemInfo);
        }

        return itemsMap;
    }
}
