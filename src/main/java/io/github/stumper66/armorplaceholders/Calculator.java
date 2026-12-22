package io.github.stumper66.armorplaceholders;

import io.github.stumper66.armorplaceholders.definitions.EnchantmentInfo;
import io.github.stumper66.armorplaceholders.definitions.ItemInfo;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Calculator {
    public record ConfigSnapshot(
            @NotNull MiscOptions miscOptions,
            @NotNull EnumMap<Material, ItemInfo> itemsMap,
            @NotNull Map<Enchantment, EnchantmentInfo> enchantmentsMap
    ) {}

    private record CachedScore(double score, long expiresAtMs) {}

    private volatile ConfigSnapshot snapshot = new ConfigSnapshot(
            new MiscOptions(),
            new EnumMap<>(Material.class),
            Collections.emptyMap()
    );

    private final ConcurrentHashMap<UUID, CachedScore> scoreCache = new ConcurrentHashMap<>();

    public ConfigSnapshot getSnapshot() {
        return snapshot;
    }

    public void updateConfig(
            final @NotNull MiscOptions miscOptions,
            final @NotNull EnumMap<Material, ItemInfo> itemsMap,
            final @NotNull Map<Enchantment, EnchantmentInfo> enchantmentsMap
    ) {
        this.snapshot = new ConfigSnapshot(miscOptions, itemsMap, Map.copyOf(enchantmentsMap));
        this.scoreCache.clear();
    }

    public void invalidatePlayer(final @NotNull UUID uuid) {
        scoreCache.remove(uuid);
    }

    public void clearCache() {
        scoreCache.clear();
    }

    /**
     * Zero-allocation fast path for PlaceholderAPI queries with optional TTL caching.
     */
    public double calculatePlayerScore(final @NotNull Player player) {
        final ConfigSnapshot snap = this.snapshot;
        final long ttl = snap.miscOptions().cacheTtlMs;

        if (ttl > 0L) {
            final UUID uuid = player.getUniqueId();
            final long now = System.currentTimeMillis();
            final CachedScore cached = scoreCache.get(uuid);
            if (cached != null && now < cached.expiresAtMs()) {
                return cached.score();
            }

            final double computed = computeFastScore(player, snap);
            scoreCache.put(uuid, new CachedScore(computed, now + ttl));
            return computed;
        }

        return computeFastScore(player, snap);
    }

    private double computeFastScore(final @NotNull Player player, final @NotNull ConfigSnapshot snap) {
        final MiscOptions opts = snap.miscOptions();
        float score = 0.0f;

        final EntityEquipment ee = player.getEquipment();
        if (ee != null) {
            if (opts.checkArmor) {
                score += checkItemFast(ee.getHelmet(), snap);
                score += checkItemFast(ee.getChestplate(), snap);
                score += checkItemFast(ee.getLeggings(), snap);
                score += checkItemFast(ee.getBoots(), snap);
            }
            if (opts.checkMainHand) {
                score += checkItemFast(ee.getItemInMainHand(), snap);
            }
            if (opts.checkOffHand) {
                score += checkItemFast(ee.getItemInOffHand(), snap);
            }
        }

        if (opts.checkAttributes && !opts.attributes.isEmpty()) {
            for (final Map.Entry<Attribute, Float> entry : opts.attributes.entrySet()) {
                final AttributeInstance attInst = player.getAttribute(entry.getKey());
                if (attInst != null) {
                    score += (float) attInst.getValue() * entry.getValue();
                }
            }
        }

        if (opts.finalScale != 1.0f) {
            score *= opts.finalScale;
        }

        double rounded = Utils.roundToTwo(score);
        if (opts.finalScoreCap != null && rounded > opts.finalScoreCap) {
            rounded = opts.finalScoreCap;
        }
        return rounded;
    }

    private float checkItemFast(final @Nullable ItemStack item, final @NotNull ConfigSnapshot snap) {
        if (item == null || item.getType().isAir()) return 0.0f;

        final MiscOptions opts = snap.miscOptions();
        final Material type = item.getType();
        final ItemInfo itemInfo = snap.itemsMap().get(type);
        if (opts.onlyIncludeDefinedItems && itemInfo == null) return 0.0f;

        float itemScore = itemInfo != null ? itemInfo.value : opts.itemDefaultValue;

        if (!item.hasItemMeta()) {
            return Math.max(0.0f, itemScore);
        }

        final ItemMeta meta = item.getItemMeta();
        if (meta == null) return Math.max(0.0f, itemScore);

        double percentDamaged = 0.0;
        if (opts.useItemDamageScale && meta instanceof Damageable dam && dam.hasDamage()) {
            final short maxDurability = type.getMaxDurability();
            if (maxDurability > 0) {
                percentDamaged = Utils.roundToTwo((double) dam.getDamage() / (double) maxDurability * 100.0);
            }
        }

        float enchantmentScore = 0.0f;
        if (meta.hasEnchants()) {
            final Map<Enchantment, EnchantmentInfo> enchMap = snap.enchantmentsMap();
            for (final Map.Entry<Enchantment, Integer> entry : meta.getEnchants().entrySet()) {
                final Enchantment enchantment = entry.getKey();
                final int enchantmentLevel = entry.getValue();
                float levelScale = opts.enchantmentLevelScale;
                float value;
                boolean hadLevelAssignment = false;

                final EnchantmentInfo ei = enchMap.get(enchantment);
                if (ei != null) {
                    value = ei.value;
                    if (ei.levelScale != null) levelScale = ei.levelScale;
                    final Double assigned = ei.levelAssignments.get(enchantmentLevel);
                    if (assigned != null) {
                        value = assigned.floatValue();
                        hadLevelAssignment = true;
                    }
                } else {
                    value = opts.enchantmentDefaultValue;
                }

                enchantmentScore += hadLevelAssignment
                        ? value
                        : value * ((float) enchantmentLevel * levelScale);
            }
        }

        if (percentDamaged > 0.0) {
            final float preScore = opts.applyDamageScaleToEnchantments
                    ? itemScore + enchantmentScore
                    : itemScore;
            itemScore -= (float) Utils.roundToTwo(preScore * percentDamaged * 0.01);
        }

        itemScore += enchantmentScore;
        return Math.max(0.0f, itemScore);
    }

    /**
     * Thread-safe calculation with optional detailed breakdown (used by /aph calculate).
     */
    public CalculateResult calculatePlayerNumber(final @NotNull Player player, final boolean showInfo) {
        if (!showInfo) {
            return new CalculateResult(calculatePlayerScore(player), "");
        }

        final ConfigSnapshot snap = this.snapshot;
        final MiscOptions opts = snap.miscOptions();
        final StringBuilder calculateInfo = new StringBuilder(256);
        final String separators = "&l------------------------------&r";
        calculateInfo.append(separators);

        final int[] itemCount = new int[]{0};
        float score = 0.0f;

        final EntityEquipment ee = player.getEquipment();
        if (ee != null) {
            if (opts.checkArmor) {
                score += checkItemDetailed(ee.getHelmet(), "Helmet", snap, itemCount, calculateInfo);
                score += checkItemDetailed(ee.getChestplate(), "Chestplate", snap, itemCount, calculateInfo);
                score += checkItemDetailed(ee.getLeggings(), "Leggings", snap, itemCount, calculateInfo);
                score += checkItemDetailed(ee.getBoots(), "Boots", snap, itemCount, calculateInfo);
            }
            if (opts.checkMainHand) {
                score += checkItemDetailed(ee.getItemInMainHand(), "Main-Hand", snap, itemCount, calculateInfo);
            }
            if (opts.checkOffHand) {
                score += checkItemDetailed(ee.getItemInOffHand(), "Off-Hand", snap, itemCount, calculateInfo);
            }
        }

        if (opts.checkAttributes && !opts.attributes.isEmpty()) {
            score += checkAttributesDetailed(player, snap, itemCount, calculateInfo);
        }

        String misc = null;
        if (opts.finalScale != 1.0f) {
            final float preScore = score;
            score *= opts.finalScale;
            final float difference = (float) Utils.roundToTwo(score - preScore);
            misc = String.format("\n  - Scaled %s&r (%s&r)",
                    formatPlusAndMinus(opts.finalScale), formatPlusAndMinus(difference, "&b"));
        }

        score = (float) Utils.roundToTwo(score);

        if (opts.finalScoreCap != null && score > opts.finalScoreCap) {
            score = opts.finalScoreCap;
            final String temp = " (reached cap)";
            misc = misc == null ? temp : temp + misc;
        }

        if (itemCount[0] > 0) {
            calculateInfo.append('\n');
            calculateInfo.append(separators);
            calculateInfo.append(String.format("\nTotal result: &9%s&r", score));
            if (misc != null) {
                calculateInfo.append(misc);
            }
        } else {
            calculateInfo.setLength(0);
            calculateInfo.append("No items checked");
        }

        return new CalculateResult(score, calculateInfo.toString());
    }

    private float checkAttributesDetailed(
            final @NotNull Player player,
            final @NotNull ConfigSnapshot snap,
            final int[] itemCount,
            final @NotNull StringBuilder calculateInfo
    ) {
        final StringBuilder sb = new StringBuilder();
        float result = 0.0f;

        for (final Map.Entry<Attribute, Float> entry : snap.miscOptions().attributes.entrySet()) {
            final Attribute attribute = entry.getKey();
            final AttributeInstance attInst = player.getAttribute(attribute);
            if (attInst == null) continue;

            final float thisResult = (float) attInst.getValue() * entry.getValue();
            result += thisResult;

            if (!sb.isEmpty()) sb.append('\n');
            sb.append(String.format("  - &7&o%s&r (&c%s&r)",
                    attribute.getKey().getKey(), formatPlusAndMinus(thisResult)));
        }

        if (!sb.isEmpty()) {
            itemCount[0]++;
            calculateInfo.append('\n');
            calculateInfo.append(String.format("[%s] Attributes (%s&r)\n",
                    itemCount[0], formatPlusAndMinus(result)));
            calculateInfo.append(sb);
        }

        return result;
    }

    private float checkItemDetailed(
            final @Nullable ItemStack item,
            final @NotNull String description,
            final @NotNull ConfigSnapshot snap,
            final int[] itemCount,
            final @NotNull StringBuilder calculateInfo
    ) {
        if (item == null || item.getType().isAir()) return 0.0f;

        final MiscOptions opts = snap.miscOptions();
        final Material type = item.getType();
        final ItemInfo itemInfo = snap.itemsMap().get(type);
        if (opts.onlyIncludeDefinedItems && itemInfo == null) return 0.0f;

        itemCount[0]++;
        float itemScore = itemInfo != null ? itemInfo.value : opts.itemDefaultValue;
        final float noEnchantmentScore = itemScore;

        final ItemMeta meta = item.hasItemMeta() ? item.getItemMeta() : null;
        if (meta == null) {
            appendItemSummary(calculateInfo, itemCount[0], description, type, noEnchantmentScore, null, 0.0, 0.0);
            return Math.max(0.0f, itemScore);
        }

        double percentDamaged = 0.0;
        if (opts.useItemDamageScale && meta instanceof Damageable dam && dam.hasDamage()) {
            final short maxDurability = type.getMaxDurability();
            if (maxDurability > 0) {
                percentDamaged = Utils.roundToTwo((double) dam.getDamage() / (double) maxDurability * 100.0);
            }
        }

        final StringBuilder sbEnchantments = new StringBuilder();
        float enchantmentScore = 0.0f;
        if (meta.hasEnchants()) {
            final Map<Enchantment, EnchantmentInfo> enchMap = snap.enchantmentsMap();
            for (final Map.Entry<Enchantment, Integer> entry : meta.getEnchants().entrySet()) {
                final Enchantment enchantment = entry.getKey();
                final int enchantmentLevel = entry.getValue();
                float levelScale = opts.enchantmentLevelScale;
                float value;
                boolean hadLevelAssignment = false;

                final EnchantmentInfo ei = enchMap.get(enchantment);
                if (ei != null) {
                    value = ei.value;
                    if (ei.levelScale != null) levelScale = ei.levelScale;
                    final Double assigned = ei.levelAssignments.get(enchantmentLevel);
                    if (assigned != null) {
                        value = assigned.floatValue();
                        hadLevelAssignment = true;
                    }
                } else {
                    value = opts.enchantmentDefaultValue;
                }

                final float totalValue = hadLevelAssignment
                        ? value
                        : value * ((float) enchantmentLevel * levelScale);

                final String enchantName = Utils.capitalize(enchantment.getKey().value());
                sbEnchantments.append(String.format("\n  - &7&o%s %s&r (%s&r)",
                        enchantName, enchantmentLevel, formatPlusAndMinus(totalValue, "&b")));
                enchantmentScore += totalValue;
            }
        }

        double damageDiff = 0.0;
        if (percentDamaged > 0.0) {
            final float preScore = opts.applyDamageScaleToEnchantments
                    ? itemScore + enchantmentScore
                    : itemScore;
            damageDiff = Utils.roundToTwo(preScore * percentDamaged * 0.01);
            itemScore -= (float) damageDiff;
        }

        itemScore += enchantmentScore;
        if (itemScore < 0.0f) itemScore = 0.0f;

        appendItemSummary(calculateInfo, itemCount[0], description, type, noEnchantmentScore, sbEnchantments, percentDamaged, damageDiff);
        return itemScore;
    }

    private void appendItemSummary(
            final @NotNull StringBuilder calculateInfo,
            final int count,
            final @NotNull String description,
            final @NotNull Material type,
            final float noEnchantmentScore,
            final @Nullable StringBuilder sbEnchantments,
            final double percentDamaged,
            final double damageDiff
    ) {
        calculateInfo.append('\n');
        final String friendlyName = Utils.capitalize(type.name());
        calculateInfo.append(String.format("[%s] %s: &7&o%s&r (%s&r)",
                count, description, friendlyName, formatPlusAndMinus(noEnchantmentScore)));
        if (sbEnchantments != null && !sbEnchantments.isEmpty()) {
            calculateInfo.append(sbEnchantments);
        }
        if (percentDamaged > 0.0) {
            calculateInfo.append(String.format("\n  - &7&oDamage&r (&c-%s&r)", damageDiff));
        }
    }

    @Contract(pure = true)
    private @NotNull String formatPlusAndMinus(final float value) {
        return formatPlusAndMinus(value, "&9");
    }

    @Contract(pure = true)
    private @NotNull String formatPlusAndMinus(final float value, final @NotNull String colorCode) {
        if (value > 0.0f) {
            return colorCode + "+" + value;
        } else if (value == 0.0f) {
            return colorCode + value;
        } else {
            return "&c" + value;
        }
    }
}
