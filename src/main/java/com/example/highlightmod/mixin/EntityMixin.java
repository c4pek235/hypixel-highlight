package com.example.highlightmod.mixin;

import com.example.highlightmod.HighlightManager;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forces the vanilla glow outline (which renders through walls) on entities
 * that the highlight manager has picked, and tints it with the chosen colour.
 * Purely client-side: nothing is sent to the server.
 */
@Mixin(Entity.class)
public abstract class EntityMixin {

    @Inject(method = "isCurrentlyGlowing", at = @At("HEAD"), cancellable = true)
    private void highlightmod$forceGlow(CallbackInfoReturnable<Boolean> cir) {
        if (HighlightManager.isHighlighted((Entity) (Object) this)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void highlightmod$outlineColor(CallbackInfoReturnable<Integer> cir) {
        if (HighlightManager.isHighlighted((Entity) (Object) this)) {
            cir.setReturnValue(HighlightManager.getColor());
        }
    }
}
