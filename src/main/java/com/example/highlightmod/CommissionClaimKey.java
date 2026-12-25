package com.example.highlightmod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * One key that claims a finished commission while the Commissions menu is open.
 * One press sends exactly one click; holding the key does not repeat it.
 */
public final class CommissionClaimKey {

    private static KeyMapping key;
    private static boolean held = false;

    public static void register() {
        key = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.hypixelhighlight.claim", InputConstants.UNKNOWN.getValue(),
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("hypixelhighlight", "main"))));

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> menu)) return;
            if (!screen.getTitle().getString().equals("Commissions")) return;
            held = false;
            ScreenKeyboardEvents.afterKeyPress(screen).register((current, event) -> {
                if (!key.matches(event) || held) return;
                held = true;
                claim(client, menu);
            });
            ScreenKeyboardEvents.afterKeyRelease(screen).register((current, event) -> {
                if (key.matches(event)) held = false;
            });
        });
    }

    private static void claim(Minecraft client, AbstractContainerScreen<?> screen) {
        if (client.player == null || client.gameMode == null) return;
        for (Slot slot : screen.getMenu().slots) {
            if (slot.container == client.player.getInventory() || !claimable(slot.getItem())) continue;
            client.gameMode.handleContainerInput(
                screen.getMenu().containerId, slot.index, 0, ContainerInput.PICKUP, client.player);
            return;
        }
    }

    /** A "Commission #n" item whose lore says COMPLETED. */
    private static boolean claimable(ItemStack stack) {
        if (stack.isEmpty() || !stack.getHoverName().getString().startsWith("Commission #")) return false;
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return false;
        for (Component line : lore.lines()) {
            if (line.getString().contains("COMPLETED")) return true;
        }
        return false;
    }
}
