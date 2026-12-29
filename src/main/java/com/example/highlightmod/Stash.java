package com.example.highlightmod;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the player owns, by SkyBlock item id. Sacks, backpacks and the ender chest are
 * remembered each time they are opened. Only reads; sends nothing to the server.
 */
public final class Stash {

    private static final Pattern STORAGE = Pattern.compile(".* Sack|.*Backpack.*|Ender Chest.*");
    private static final Pattern STORED = Pattern.compile("Stored: ([\\d.,]+[kKmM]?)/");

    private static Map<String, Map<String, Long>> containers = new HashMap<>();
    /** Lower-case item name to id, for sack entries that carry no id. */
    static final Map<String, String> idsByName = new HashMap<>();
    private static int ticks = 0;

    public static void tick(Minecraft client) {
        if (++ticks % 10 != 0 || client.player == null) return;
        if (!(client.gui.screen() instanceof AbstractContainerScreen<?> screen)) return;
        String title = screen.getTitle().getString().replaceAll("§.", "").trim();
        if (!STORAGE.matcher(title).matches()) return;
        boolean sack = title.endsWith(" Sack");
        CraftFlipScreen.loadRecipes(); // fills idsByName

        Map<String, Long> found = new HashMap<>();
        boolean sawSomething = false;
        for (Slot slot : screen.getMenu().slots) {
            if (slot.container == client.player.getInventory()) continue;
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            if (sack) {
                long stored = stored(stack);
                if (stored < 0) continue;
                sawSomething = true;
                String id = id(stack);
                if (id.isEmpty()) id = idsByName.getOrDefault(plainName(stack), "");
                if (!id.isEmpty() && stored > 0) found.merge(id, stored, Long::sum);
            } else {
                sawSomething = true; // menu buttons and glass panes have no id
                String id = id(stack);
                if (!id.isEmpty()) found.merge(id, (long) stack.getCount(), Long::sum);
            }
        }
        if (sawSomething && !found.equals(containers.get(title))) {
            containers.put(title, found);
            save();
        }
    }

    private static String plainName(ItemStack stack) {
        return stack.getHoverName().getString().replaceAll("§.", "").trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static String id(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getStringOr("id", "");
    }

    /** The "Stored: 1,234/10k" number of a sack entry, or -1 if this is not one. */
    private static long stored(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return -1;
        for (Component line : lore.lines()) {
            Matcher m = STORED.matcher(line.getString().replaceAll("§.", ""));
            if (!m.find()) continue;
            String text = m.group(1).replace(",", "").toLowerCase(java.util.Locale.ROOT);
            double factor = text.endsWith("k") ? 1e3 : text.endsWith("m") ? 1e6 : 1;
            if (factor > 1) text = text.substring(0, text.length() - 1);
            try {
                return Math.round(Double.parseDouble(text) * factor);
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }

    /** Inventory right now, plus everything remembered from storage. */
    static Map<String, Long> totals(Minecraft client) {
        Map<String, Long> all = new HashMap<>();
        for (Map<String, Long> container : containers.values()) {
            container.forEach((id, n) -> all.merge(id, n, Long::sum));
        }
        if (client.player != null) {
            var inventory = client.player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                ItemStack stack = inventory.getItem(i);
                if (stack.isEmpty()) continue;
                String id = id(stack);
                if (!id.isEmpty()) all.merge(id, (long) stack.getCount(), Long::sum);
            }
        }
        return all;
    }

    static int remembered() {
        return containers.size();
    }

    static void reset() {
        containers.clear();
        save();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("hypixel-highlight-stash.json");
    }

    public static void load() {
        if (!Files.exists(file())) return;
        try (Reader reader = Files.newBufferedReader(file())) {
            Map<String, Map<String, Long>> saved = new Gson().fromJson(reader,
                new TypeToken<Map<String, Map<String, Long>>>() {}.getType());
            if (saved != null) containers = saved;
        } catch (IOException | RuntimeException ignored) {}
    }

    private static void save() {
        try (Writer writer = Files.newBufferedWriter(file())) {
            new Gson().toJson(containers, writer);
        } catch (IOException ignored) {}
    }
}
