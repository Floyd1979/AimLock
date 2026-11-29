package com.divinitysreach.aimlock.mixin;

import com.divinitysreach.aimlock.AimLockClient;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Blocks mouse look on the local player while the lock is on. */
@Mixin(Entity.class)
public abstract class EntityTurnMixin {
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void aimlock$blockTurn(double yo, double xo, CallbackInfo ci) {
        if (AimLockClient.locked && (Object) this == Minecraft.getInstance().player) {
            ci.cancel();
        }
    }
}
