package org.betterLostItems.salts_lighting.mixin;

import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LightEngine.class)
public interface LightEngineAccessor {
    @Invoker("clearChunkCache")
    void salts$clearChunkCache();
}
