package com.example.highlightmod;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;

/**
 * Keeps track of which entities should glow.
 *
 * Hypixel SkyBlock mobs show their name ("[Lv100] Glacite Walker 1.5M") on a
 * separate invisible armor stand floating above them. So we:
 *   1. find armor stands (or mobs) whose name contains one of the search terms
 *   2. highlight the living entity standing right under that name tag
 */
public final class HighlightManager {

    private static final Set<String> queries = new ConcurrentSkipListSet<>();
    private static final Set<Integer> highlighted = ConcurrentHashMap.newKeySet();

    private static volatile int color = 0xFF5555;
    private static volatile boolean enabled = true;
    private static int tickCounter = 0;

    private HighlightManager() {}

    // ------------------------------------------------------------ queries

    public static boolean add(String name) {
        boolean added = queries.add(normalize(name));
        save();
        return added;
    }

    public static boolean remove(String name) {
        boolean removed = queries.remove(normalize(name));
        save();
        return removed;
    }

    public static void clear() {
        queries.clear();
        highlighted.clear();
        save();
    }

    public static List<String> list() {
        return new ArrayList<>(queries);
    }

    public static boolean toggle() {
        enabled = !enabled;
        if (!enabled) highlighted.clear();
        save();
        return enabled;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static int getColor() {
        return color;
    }

    public static void setColor(int rgb) {
        color = rgb & 0xFFFFFF;
        save();
    }

    public static boolean isHighlighted(Entity entity) {
        return enabled && highlighted.contains(entity.getId());
    }

    // ------------------------------------------------------------ scanning

    /**
     * True if the object's class, or any parent class, has this simple name.
     * Used instead of EntityType constants / class imports, whose names and
     * packages changed in 26.x. (26.x is unobfuscated, so the names are real.)
     */
    private static boolean isNamed(Object o, String simpleName) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getSimpleName().equals(simpleName)) return true;
        }
        return false;
    }

    public static void tick(Minecraft client) {
        ClientLevel level = client.level;
        LocalPlayer self = client.player;
        if (level == null || self == null) {
            highlighted.clear();
            return;
        }
        if (++tickCounter % 5 != 0) return; // scan 4x per second

        if (!enabled || queries.isEmpty()) {
            highlighted.clear();
            return;
        }

        List<Entity> nameTags = new ArrayList<>();
        List<LivingEntity> candidates = new ArrayList<>();
        Set<Integer> found = new HashSet<>();

        AABB area = self.getBoundingBox().inflate(80.0);
        for (Entity e : level.getEntities((Entity) null, area, entity -> true)) {
            if (isNamed(e, "ArmorStand")) {
                if (matches(e.getCustomName())) nameTags.add(e);
            } else if (e instanceof LivingEntity living && living != self && living.isAlive()) {
                // Real players use random (v4) UUIDs; Hypixel NPC/mob "players" don't.
                if (isNamed(e, "Player") && living.getUUID().version() == 4) continue;

                if (matches(living.getCustomName())) {
                    found.add(living.getId()); // mob carries its own matching name
                } else {
                    candidates.add(living);
                }
            }
        }

        for (Entity tag : nameTags) {
            LivingEntity best = null;
            double bestDist = Double.MAX_VALUE;
            for (LivingEntity mob : candidates) {
                double dy = tag.getY() - mob.getY();
                if (dy < -0.5 || dy > 4.0) continue; // tag floats above the mob's feet
                double dx = mob.getX() - tag.getX();
                double dz = mob.getZ() - tag.getZ();
                double dist = dx * dx + dz * dz;
                if (dist > 2.25) continue; // within ~1.5 blocks horizontally
                if (dist < bestDist) {
                    bestDist = dist;
                    best = mob;
                }
            }
            if (best != null) found.add(best.getId());
        }

        highlighted.retainAll(found);
        highlighted.addAll(found);
    }

    private static boolean matches(Component name) {
        if (name == null) return false;
        String plain = normalize(name.getString());
        for (String q : queries) {
            if (plain.contains(q)) return true;
        }
        return false;
    }

    private static String normalize(String s) {
        return s.replaceAll("§.", "").trim().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------ persistence

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("hypixel-highlight.txt");
    }

    public static void load() {
        Path f = file();
        if (!Files.exists(f)) return;
        try {
            for (String line : Files.readAllLines(f)) {
                line = line.trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("color=")) {
                    try {
                        color = Integer.parseInt(line.substring(6), 16) & 0xFFFFFF;
                    } catch (NumberFormatException ignored) {}
                } else if (line.startsWith("enabled=")) {
                    enabled = Boolean.parseBoolean(line.substring(8));
                } else {
                    queries.add(line.toLowerCase(Locale.ROOT));
                }
            }
        } catch (IOException ignored) {}
    }

    private static void save() {
        List<String> lines = new ArrayList<>();
        lines.add("color=" + String.format("%06x", color));
        lines.add("enabled=" + enabled);
        lines.addAll(queries);
        try {
            Files.write(file(), lines);
        } catch (IOException ignored) {}
    }
}
