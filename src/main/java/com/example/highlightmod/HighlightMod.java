package com.example.highlightmod;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;

import java.util.List;

public class HighlightMod implements ClientModInitializer {

    // Plain RGB colours (ChatFormatting changed a lot in 26.2, so we avoid it)
    private static final int GREEN = 0x55FF55;
    private static final int YELLOW = 0xFFFF55;
    private static final int RED = 0xFF5555;
    private static final int AQUA = 0x55FFFF;
    private static final int GOLD = 0xFFAA00;

    @Override
    public void onInitializeClient() {
        HighlightManager.load();
        ClientTickEvents.END_CLIENT_TICK.register(HighlightManager::tick);

        CommissionClaimKey.register();

        Stash.load();
        ClientTickEvents.END_CLIENT_TICK.register(Stash::tick);
        ClientTickEvents.END_CLIENT_TICK.register(CraftFlipScreen::tick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) ->
            dispatcher.register(
                ClientCommands.literal("craftflip")
                    .executes(ctx -> {
                        CraftFlipScreen.request();
                        return 1;
                    })
                    .then(ClientCommands.literal("reset")
                        .executes(ctx -> {
                            Stash.reset();
                            msg(ctx.getSource(), "Forgot remembered storage. Open it again.", GREEN);
                            return 1;
                        }))));

        ClientTickEvents.END_CLIENT_TICK.register(SbXpPopup::tick);
        SbXpPopup.registerScreens();
        HudElementRegistry.addLast(
            Identifier.fromNamespaceAndPath("hypixelhighlight", "sb_xp_popup"),
            SbXpPopup::render);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) ->
            dispatcher.register(
                ClientCommands.literal("sbxp")
                    .executes(ctx -> {
                        SbXpPopup.preview();
                        return 1;
                    })
                    .then(ClientCommands.literal("toggle")
                        .executes(ctx -> {
                            SbXpPopup.enabled = !SbXpPopup.enabled;
                            msg(ctx.getSource(), "SkyBlock XP popup " + (SbXpPopup.enabled ? "ON" : "OFF"), GREEN);
                            return 1;
                        }))));

        CommissionTitle.load();
        ClientTickEvents.END_CLIENT_TICK.register(CommissionTitle::tick);
        HudElementRegistry.addLast(
            Identifier.fromNamespaceAndPath("hypixelhighlight", "commission_title"),
            CommissionTitle::render);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) ->
            dispatcher.register(
                ClientCommands.literal("commtitle")
                    .executes(ctx -> {
                        CommissionTitle.requestEditor();
                        return 1;
                    })
                    .then(ClientCommands.literal("next")
                        .executes(ctx -> {
                            String name = CommissionTitle.next();
                            msg(ctx.getSource(), name == null
                                ? "No collector commissions found" : "Focusing: " + name,
                                name == null ? RED : GREEN);
                            return 1;
                        }))
                    .then(ClientCommands.literal("focus")
                        .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                            .executes(ctx -> {
                                String name = StringArgumentType.getString(ctx, "name")
                                    .trim().toLowerCase(java.util.Locale.ROOT);
                                CommissionTitle.focus = name.equals("auto") ? "" : name;
                                CommissionTitle.save();
                                msg(ctx.getSource(), CommissionTitle.focus.isEmpty()
                                    ? "Showing the one closest to done" : "Focusing: " + name, GREEN);
                                return 1;
                            })))
                    .then(ClientCommands.literal("icon")
                        .executes(ctx -> {
                            CommissionTitle.icon = switch (CommissionTitle.icon) {
                                case "left" -> "right";
                                case "right" -> "off";
                                default -> "left";
                            };
                            CommissionTitle.save();
                            msg(ctx.getSource(), "Icon: " + CommissionTitle.icon, GREEN);
                            return 1;
                        }))
                    .then(ClientCommands.literal("toggle")
                        .executes(ctx -> {
                            CommissionTitle.enabled = !CommissionTitle.enabled;
                            CommissionTitle.save();
                            msg(ctx.getSource(), "Commission title " + (CommissionTitle.enabled ? "ON" : "OFF"), GREEN);
                            return 1;
                        }))
                    .then(ClientCommands.literal("popup")
                        .executes(ctx -> {
                            CommissionTitle.popup = !CommissionTitle.popup;
                            CommissionTitle.save();
                            msg(ctx.getSource(), CommissionTitle.popup
                                ? "Title shows only when progress changes" : "Title always shows", GREEN);
                            return 1;
                        }))
                    .then(ClientCommands.literal("color")
                        .then(ClientCommands.argument("hex", StringArgumentType.word())
                            .executes(ctx -> titleColor(ctx.getSource(),
                                StringArgumentType.getString(ctx, "hex")))))
            )
        );

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) ->
            dispatcher.register(
                ClientCommands.literal("highlight")
                    .executes(ctx -> help(ctx.getSource()))
                    .then(ClientCommands.literal("list")
                        .executes(ctx -> list(ctx.getSource())))
                    .then(ClientCommands.literal("clear")
                        .executes(ctx -> clear(ctx.getSource())))
                    .then(ClientCommands.literal("toggle")
                        .executes(ctx -> toggle(ctx.getSource())))
                    .then(ClientCommands.literal("remove")
                        .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                            .executes(ctx -> remove(ctx.getSource(),
                                StringArgumentType.getString(ctx, "name")))))
                    .then(ClientCommands.literal("color")
                        .then(ClientCommands.argument("hex", StringArgumentType.word())
                            .executes(ctx -> color(ctx.getSource(),
                                StringArgumentType.getString(ctx, "hex")))))
                    .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                        .executes(ctx -> add(ctx.getSource(),
                            StringArgumentType.getString(ctx, "name"))))
            )
        );
    }

    private static void msg(FabricClientCommandSource src, String text, int rgb) {
        src.sendFeedback(Component.literal("[Highlight] ").withColor(GOLD)
            .append(Component.literal(text).withColor(rgb)));
    }

    private static int titleColor(FabricClientCommandSource src, String hex) {
        try {
            CommissionTitle.color = Integer.parseInt(hex.replace("#", ""), 16) & 0xFFFFFF;
            CommissionTitle.save();
            msg(src, "Title colour set to #" + String.format("%06x", CommissionTitle.color), GREEN);
        } catch (NumberFormatException e) {
            msg(src, "Use a hex colour like ff0000 (red) or 00ffff (cyan).", RED);
        }
        return 1;
    }

    private static int help(FabricClientCommandSource src) {
        msg(src, "/highlight <mob name>  - outline mobs whose name contains this (e.g. glacite walker)", YELLOW);
        msg(src, "/highlight remove <mob name>  |  list  |  clear  |  toggle  |  color <rrggbb>", YELLOW);
        return 1;
    }

    private static int add(FabricClientCommandSource src, String name) {
        if (name.isBlank()) return help(src);
        if (HighlightManager.add(name)) {
            msg(src, "Now highlighting: " + name.trim(), GREEN);
        } else {
            msg(src, "Already highlighting: " + name.trim(), YELLOW);
        }
        return 1;
    }

    private static int remove(FabricClientCommandSource src, String name) {
        if (HighlightManager.remove(name)) {
            msg(src, "Stopped highlighting: " + name.trim(), GREEN);
        } else {
            msg(src, "Not in your list: " + name.trim(), RED);
        }
        return 1;
    }

    private static int list(FabricClientCommandSource src) {
        List<String> names = HighlightManager.list();
        if (names.isEmpty()) {
            msg(src, "Nothing is being highlighted. Try /highlight glacite walker", YELLOW);
        } else {
            msg(src, "Highlighting (" + (HighlightManager.isEnabled() ? "on" : "OFF") + "): "
                + String.join(", ", names), AQUA);
        }
        return 1;
    }

    private static int clear(FabricClientCommandSource src) {
        HighlightManager.clear();
        msg(src, "Cleared all highlights.", GREEN);
        return 1;
    }

    private static int toggle(FabricClientCommandSource src) {
        boolean on = HighlightManager.toggle();
        msg(src, "Highlighting is now " + (on ? "ON" : "OFF"), on ? GREEN : RED);
        return 1;
    }

    private static int color(FabricClientCommandSource src, String hex) {
        try {
            int rgb = Integer.parseInt(hex.replace("#", ""), 16);
            HighlightManager.setColor(rgb);
            msg(src, "Outline colour set to #" + String.format("%06x", rgb & 0xFFFFFF), GREEN);
        } catch (NumberFormatException e) {
            msg(src, "Use a hex colour like ff0000 (red) or 00ffff (cyan).", RED);
        }
        return 1;
    }
}
