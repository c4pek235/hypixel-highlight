package com.example.highlightmod;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.joml.Matrix3x2fStack;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Big movable on-screen text showing progress of "... Collector" commissions.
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
    // Position of the text's centre, as a fraction of the screen
    public static float x = 0.5F;
    public static float y = 0.25F;

    private static volatile List<String> lines = List.of();
    private static final Map<String, String> last = new HashMap<>();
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
            last.clear();
            return;
        }

        List<String> found = new ArrayList<>();
        Map<String, String> now = new HashMap<>();
        for (PlayerInfo info : client.getConnection().getListedOnlinePlayers()) {
            Component name = info.getTabListDisplayName();
            if (name == null) continue;
            Matcher m = LINE.matcher(name.getString().replaceAll("§.", "").trim());
            if (!m.matches()) continue;
            found.add(m.group(1) + ": " + m.group(2));
            now.put(m.group(1), m.group(2));
        }
        if (!now.equals(last) && !now.isEmpty()) {
            popupUntil = System.currentTimeMillis() + POPUP_MS;
        }
        last.clear();
        last.putAll(now);
        found.sort(null);
        lines = found;
    }

    public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        if (!enabled || lines.isEmpty()) return;
        if (Minecraft.getInstance().gui.screen() instanceof TitleEditScreen) return;
        if (popup && System.currentTimeMillis() > popupUntil) return;
        draw(graphics, lines);
    }

    static List<String> previewLines() {
        return lines.isEmpty() ? List.of("Umber Collector: 45%") : lines;
    }

    static void draw(GuiGraphicsExtractor graphics, List<String> text) {
        Minecraft client = Minecraft.getInstance();
        Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(graphics.guiWidth() * x, graphics.guiHeight() * y);
        pose.scale(scale, scale);
        int top = -(text.size() * client.font.lineHeight) / 2;
        for (String line : text) {
            int rgb = line.endsWith("DONE") ? 0x55FF55 : color;
            graphics.text(client.font, line, -client.font.width(line) / 2, top, 0xFF000000 | rgb, true);
            top += client.font.lineHeight;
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
        try (Writer writer = Files.newBufferedWriter(file())) {
            p.store(writer, "Commission title");
        } catch (IOException ignored) {}
    }
}
