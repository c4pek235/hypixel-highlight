package com.example.highlightmod;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** SkyHanni-style position editor: grab the box and drag it. */
public class TitleEditScreen extends Screen {

    private boolean dragging = false;
    private double grabX;
    private double grabY;

    public TitleEditScreen() {
        super(Component.literal("Move commission title"));
    }

    private boolean over(double mouseX, double mouseY) {
        int[] b = CommissionTitle.bounds(this.width, this.height, CommissionTitle.previewLine());
        return mouseX >= b[0] && mouseX <= b[2] && mouseY >= b[1] && mouseY <= b[3];
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        String line = CommissionTitle.previewLine();
        int[] b = CommissionTitle.bounds(this.width, this.height, line);
        boolean hot = dragging || over(mouseX, mouseY);
        graphics.fill(b[0], b[1], b[2], b[3], hot ? 0x80808080 : 0x40808080);
        graphics.outline(b[0], b[1], b[2] - b[0], b[3] - b[1], hot ? 0xFFFFFFFF : 0xFFAAAAAA);
        CommissionTitle.draw(graphics, line);

        graphics.centeredText(this.font, "Drag to move, scroll to resize, arrows to nudge, R to reset, Esc to save",
            this.width / 2, this.height - 30, 0xFFFFFFFF);
        graphics.centeredText(this.font, String.format("x %d  y %d  size %.2f",
            Math.round(this.width * CommissionTitle.x), Math.round(this.height * CommissionTitle.y),
            CommissionTitle.scale), this.width / 2, this.height - 18, 0xFFAAAAAA);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (over(event.x(), event.y())) {
            dragging = true;
            grabX = event.x() - this.width * CommissionTitle.x;
            grabY = event.y() - this.height * CommissionTitle.y;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragging) moveTo(event.x() - grabX, event.y() - grabY);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        return true;
    }

    private void moveTo(double centreX, double centreY) {
        CommissionTitle.x = (float) Math.clamp(centreX / this.width, 0.0, 1.0);
        CommissionTitle.y = (float) Math.clamp(centreY / this.height, 0.0, 1.0);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        double cx = this.width * CommissionTitle.x;
        double cy = this.height * CommissionTitle.y;
        switch (event.key()) {
            case InputConstants.KEY_LEFT -> moveTo(cx - 1, cy);
            case InputConstants.KEY_RIGHT -> moveTo(cx + 1, cy);
            case InputConstants.KEY_UP -> moveTo(cx, cy - 1);
            case InputConstants.KEY_DOWN -> moveTo(cx, cy + 1);
            case InputConstants.KEY_R -> {
                CommissionTitle.x = 0.5F;
                CommissionTitle.y = 0.25F;
                CommissionTitle.scale = 2.0F;
            }
            default -> {
                return super.keyPressed(event);
            }
        }
        return true;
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
