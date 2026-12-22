package com.example.highlightmod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Drag to move the title, scroll to resize it, Esc to save. */
public class TitleEditScreen extends Screen {

    public TitleEditScreen() {
        super(Component.literal("Move commission title"));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(this.font, "Drag to move, scroll to resize, Esc to save",
            this.width / 2, this.height - 30, 0xFFFFFFFF);
        CommissionTitle.draw(graphics, CommissionTitle.previewLines());
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        moveTo(event.x(), event.y());
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        moveTo(event.x(), event.y());
        return true;
    }

    private void moveTo(double mouseX, double mouseY) {
        CommissionTitle.x = (float) Math.clamp(mouseX / this.width, 0.0, 1.0);
        CommissionTitle.y = (float) Math.clamp(mouseY / this.height, 0.0, 1.0);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        CommissionTitle.scale = (float) Math.clamp(CommissionTitle.scale + scrollY * 0.25, 0.5, 6.0);
        return true;
    }

    @Override
    public void removed() {
        CommissionTitle.save();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
