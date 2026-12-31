package com.example.highlightmod;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bar that slides down from the top when SkyBlock XP is gained. Reads the
 * "SB Level" line of the tab list; sends nothing to the server.
 */
public final class SbXpPopup {

    // e.g. " SB Level: [290] 81/100 XP"
    private static final Pattern LINE =
        Pattern.compile("^SB Level: \\[(\\d+)]\\s*(\\d+)\\D100 XP");

    private static final long SLIDE_MS = 300;
    private static final long WAIT_MS = 400;  // after sliding in, before the bar moves
    private static final long FILL_MS = 1500;
    private static final long HOLD_MS = 2000; // after the bar stops

    private static final Identifier ICON =
        Identifier.fromNamespaceAndPath("hypixelhighlight", "textures/gui/sbxp.png");

    public static boolean enabled = true;

    // XP is kept as one number, level * 100 + xp, so level ups need no special case
    private static int total = -1;
    private static double from;
    private static int gained;
    private static long shownAt = 0; // when the popup started sliding in
    private static long fillAt = 0;
    private static int ticks = 0;

    private SbXpPopup() {}

    public static void tick(Minecraft client) {
        if (++ticks % 5 != 0) return;
        if (client.player == null || client.getConnection() == null) return;
        for (PlayerInfo info : client.getConnection().getListedOnlinePlayers()) {
            Component name = info.getTabListDisplayName();
            if (name == null) continue;
            Matcher m = LINE.matcher(name.getString().replaceAll("§.", "").trim());
            if (m.find()) {
                update(Integer.parseInt(m.group(1)) * 100 + Integer.parseInt(m.group(2)));
                return;
            }
        }
    }

    private static void update(int now) {
        int before = total;
        total = now;
        // First reading, or a different profile: remember it without a popup
        if (before < 0 || now <= before || now - before > 1000) return;
        show(before, now - before);
    }

    private static void show(int before, int amount) {
        long now = System.currentTimeMillis();
        boolean visible = now < fillAt + FILL_MS + HOLD_MS;
        if (visible) { // carry on from where the bar is now
            double current = current(now);
            gained += amount;
            from = current;
            fillAt = Math.max(now, shownAt + SLIDE_MS + WAIT_MS);
        } else {
            gained = amount;
            from = before;
            shownAt = now;
            fillAt = now + SLIDE_MS + WAIT_MS;
        }
    }

    /** Shows the popup with made-up XP, without changing what was read. */
    public static void preview() {
        int base = total >= 0 ? total : 29081;
        show(base - 25, 25);
    }

    private static int target() {
        return total >= 0 ? total : 29081;
    }

    /** XP the bar is drawn at. */
    private static double current(long now) {
        double t = Math.clamp((now - fillAt) / (double) FILL_MS, 0, 1);
        double eased = 1 - Math.pow(1 - t, 3);
        return from + (target() - from) * eased;
    }

    /** Filled box with stepped, pixel-style round corners. */
    private static void rounded(GuiGraphicsExtractor g, int x, int y, int w, int h, int argb) {
        int[] inset = {3, 2, 1}; // how far the top and bottom rows are pulled in
        for (int i = 0; i < inset.length; i++) {
            g.fill(x + inset[i], y + i, x + w - inset[i], y + i + 1, argb);
            g.fill(x + inset[i], y + h - 1 - i, x + w - inset[i], y + h - i, argb);
        }
        g.fill(x, y + inset.length, x + w, y + h - inset.length, argb);
    }

    public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
        long now = System.currentTimeMillis();
        long end = fillAt + FILL_MS + HOLD_MS;
        if (!enabled || now >= end + SLIDE_MS) return;

        double slide = Math.min(1, (now - shownAt) / (double) SLIDE_MS);
        if (now > end) slide = 1 - (now - end) / (double) SLIDE_MS;
        slide = 1 - Math.pow(1 - Math.clamp(slide, 0, 1), 3);

        var font = Minecraft.getInstance().font;
        int width = 220;
        int height = 30;
        int x = (g.guiWidth() - width) / 2;
        int y = (int) Math.round(-height + slide * (height + 4));

        double value = current(now);
        int level = (int) (value / 100);
        int xp = (int) (value - level * 100);

        rounded(g, x, y, width, height, 0xFF55FFFF);
        rounded(g, x + 1, y + 1, width - 2, height - 2, 0xF0101018);

        String title = "+" + gained + " SkyBlock XP (" + xp + "/100)";
        int titleX = x + (width - font.width(title) - 16) / 2; // 12px icon and a 4px gap
        g.blit(RenderPipelines.GUI_TEXTURED, ICON, titleX, y + 3, 0, 0, 12, 12, 12, 12);
        g.text(font, title, titleX + 16, y + 5, 0xFF55FFFF, true);

        String left = String.valueOf(level);
        String right = String.valueOf(level + 1);
        g.text(font, left, x + 6, y + 18, 0xFFFFFFFF, true);
        g.text(font, right, x + width - 6 - font.width(right), y + 18, 0xFFAAAAAA, true);

        int barLeft = x + 12 + font.width(left);
        int barRight = x + width - 12 - font.width(right);
        g.fill(barLeft, y + 19, barRight, y + 24, 0xFF333344);
        int filled = (int) Math.round((barRight - barLeft) * (value - level * 100) / 100);
        g.fill(barLeft, y + 19, barLeft + filled, y + 24, 0xFF55FF55);
    }
}
