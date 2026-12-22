package com.example.highlightmod;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Movable title showing one "... Collector" commission with its item icon.
 * Reads the Commissions widget from the tab list; sends nothing to the server.
 */
public final class CommissionTitle {

    // e.g. " Umber Collector: 45%" or " Tungsten Gemstone Collector: DONE"
    private static final Pattern LINE =
        Pattern.compile("^([A-Za-z ]+ Collector): (DONE|[\\d.]+%)$");

    private static final long POPUP_MS = 4000;

    public static boolean enabled = true;
    public static boolean popup = false; // false = always visible
    public static int color = 0x55FFFF;
    public static float scale = 2.0F;
    public static String focus = "";      // empty = auto (closest to done)
    public static String icon = "left";   // left, right or off

    // Position of the title's centre, as a fraction of the screen
    public static float x = 0.5F;
    public static float y = 0.25F;

    private static volatile List<String> lines = List.of();
    private static String lastShown = "";
    // Real SkyBlock item stacks seen in the inventory, by commission name
    private static final Map<String, ItemStack> icons = new HashMap<>();
    private static long popupUntil = 0;
    private static int ticks = 0;
    private static boolean openEditor = false;

    private CommissionTitle() {}

    public static void requestEditor() {
        openEditor = true; // opened next tick, after chat has closed
    }

    public static void tick(Minecraft client) {
        if (openEditor) {
            openEditor = false;
            client.gui.setScreen(new TitleEditScreen());
        }
        if (++ticks % 10 != 0) return;
        if (client.player == null || client.getConnection() == null) {
            lines = List.of();
            lastShown = "";
            return;
        }

        List<String> found = new ArrayList<>();
        for (PlayerInfo info : client.getConnection().getListedOnlinePlayers()) {
            Component name = info.getTabListDisplayName();
            if (name == null) continue;
            Matcher m = LINE.matcher(name.getString().replaceAll("§.", "").trim());
            if (m.matches()) found.add(m.group(1) + ": " + m.group(2));
        }
        found.sort(null);
        lines = found;

        String shown = current();
        if (shown == null) {
            lastShown = "";
            return;
        }
        rememberIcon(client, nameOf(shown));
        if (!shown.equals(lastShown)) popupUntil = System.currentTimeMillis() + POPUP_MS;
        lastShown = shown;
    }

    private static String nameOf(String line) {
        return line.substring(0, line.indexOf(':'));
    }

    private static float progress(String line) {
        String value = line.substring(line.indexOf(':') + 2);
        if (value.equals("DONE")) return -1; // finished ones go last in auto mode
        try {
            return Float.parseFloat(value.replace("%", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The one commission to show: the focused one, else the closest to done. */
    static String current() {
        String best = null;
        for (String line : lines) {
            if (!focus.isEmpty() && nameOf(line).toLowerCase(Locale.ROOT).contains(focus)) return line;
            if (best == null || progress(line) > progress(best)) best = line;
        }
        return best;
    }

    /** Switches focus to the next collector commission. Returns its name, or null. */
    public static String next() {
        String now = current();
        if (now == null) return null;
        String name = nameOf(lines.get((lines.indexOf(now) + 1) % lines.size()));
        focus = name.toLowerCase(Locale.ROOT);
        save();
        return name;
    }

    private static String material(String commission) {
        return commission.replace(" Collector", "").replace(" Gemstone", "").trim();
    }

    /** Copies the real item from the inventory, if the player is carrying it. */
    private static void rememberIcon(Minecraft client, String commission) {
        String material = material(commission);
        var inventory = client.player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.isEmpty()) continue;
            String name = stack.getHoverName().getString().replaceAll("§.", "");
            if (name.equals(material) || name.equals("Enchanted " + material)
                    || name.endsWith(" " + material + " Gemstone")) {
                icons.put(commission, stack.copyWithCount(1));
                return;
            }
        }
    }

    /** Real item if we've seen it, otherwise a look-alike vanilla block. */
    private static ItemStack iconFor(String commission) {
        ItemStack real = icons.get(commission);
        if (real != null) return real;
        String id = switch (material(commission)) {
            case "Umber" -> "brown_terracotta";
            case "Tungsten" -> "clay";
            case "Glacite" -> "packed_ice";
            case "Scrap" -> "suspicious_gravel";
            case "Onyx" -> "black_stained_glass";
            case "Aquamarine" -> "blue_stained_glass";
            case "Peridot" -> "green_stained_glass";
            case "Citrine" -> "brown_stained_glass";
            case "Ruby" -> "red_stained_glass";
            case "Amber" -> "orange_stained_glass";
            case "Jade" -> "lime_stained_glass";
            case "Sapphire" -> "light_blue_stained_glass";
            case "Amethyst" -> "purple_stained_glass";
            case "Topaz" -> "yellow_stained_glass";
            case "Jasper" -> "magenta_stained_glass";
            case "Opal" -> "white_stained_glass";
            default -> "diamond_pickaxe";
        };
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id)));
    }

    public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        String line = current();
        if (!enabled || line == null) return;
        if (Minecraft.getInstance().gui.screen() instanceof TitleEditScreen) return;
        if (popup && System.currentTimeMillis() > popupUntil) return;
        draw(graphics, line);
    }

    static String previewLine() {
        String line = current();
        return line != null ? line : "Umber Collector: 45%";
    }

    /** Unscaled width of the icon plus text. */
    private static int contentWidth(String line) {
        return Minecraft.getInstance().font.width(line) + (icon.equals("off") ? 0 : 20);
    }

    /** Screen rectangle of the title as {left, top, right, bottom}. */
    static int[] bounds(int screenWidth, int screenHeight, String line) {
        float halfW = contentWidth(line) * scale / 2;
        float halfH = 8 * scale;
        float cx = screenWidth * x;
        float cy = screenHeight * y;
        return new int[] {(int) (cx - halfW) - 2, (int) (cy - halfH) - 2,
                          (int) (cx + halfW) + 2, (int) (cy + halfH) + 2};
    }

    static void draw(GuiGraphicsExtractor graphics, String line) {
        Minecraft client = Minecraft.getInstance();
        Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(graphics.guiWidth() * x, graphics.guiHeight() * y);
        pose.scale(scale, scale);

        int left = -contentWidth(line) / 2;
        int textX = left + (icon.equals("left") ? 20 : 0);
        int rgb = line.endsWith("DONE") ? 0x55FF55 : color;
        graphics.text(client.font, line, textX, -client.font.lineHeight / 2, 0xFF000000 | rgb, true);
        if (!icon.equals("off")) {
            int iconX = icon.equals("left") ? left : left + client.font.width(line) + 4;
            graphics.item(iconFor(nameOf(line)), iconX, -8);
        }
        pose.popMatrix();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("hypixel-highlight-title.properties");
    }

    public static void load() {
        if (!Files.exists(file())) return;
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(file())) {
            p.load(reader);
            enabled = Boolean.parseBoolean(p.getProperty("enabled", "true"));
            popup = Boolean.parseBoolean(p.getProperty("popup", "false"));
            color = Integer.parseInt(p.getProperty("color", "55ffff"), 16) & 0xFFFFFF;
            scale = Float.parseFloat(p.getProperty("scale", "2.0"));
            x = Float.parseFloat(p.getProperty("x", "0.5"));
            y = Float.parseFloat(p.getProperty("y", "0.25"));
            focus = p.getProperty("focus", "");
            icon = p.getProperty("icon", "left");
        } catch (IOException | NumberFormatException ignored) {}
    }

    public static void save() {
        Properties p = new Properties();
        p.setProperty("enabled", String.valueOf(enabled));
        p.setProperty("popup", String.valueOf(popup));
        p.setProperty("color", String.format("%06x", color));
        p.setProperty("scale", String.valueOf(scale));
        p.setProperty("x", String.valueOf(x));
        p.setProperty("y", String.valueOf(y));
        p.setProperty("focus", focus);
        p.setProperty("icon", icon);
        try (Writer writer = Files.newBufferedWriter(file())) {
            p.store(writer, "Commission title");
        } catch (IOException ignored) {}
    }
}
