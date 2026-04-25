package org.betterLostItems.salts_lighting.mixin;

import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LayerLightSectionStorage.class)
public interface LayerLightSectionStorageAccessor {
    @Invoker("storingLightForSection")
    boolean salts$storingLightForSection(long sectionNode);

    @Invoker("getStoredLevel")
    int salts$getStoredLevel(long blockNode);

    @Invoker("setStoredLevel")
    void salts$setStoredLevel(long blockNode, int level);

    @Invoker("getDataLayerToWrite")
    net.minecraft.world.level.chunk.DataLayer salts$getDataLayerToWrite(long sectionNode);

    @Invoker("markSectionAndNeighborsAsAffected")
    void salts$markSectionAndNeighborsAsAffected(long sectionNode);

    @Invoker("lightOnInSection")
    boolean salts$lightOnInSection(long sectionNode);

    @Invoker("hasInconsistencies")
    boolean salts$hasInconsistencies();

    @Invoker("markNewInconsistencies")
    void salts$markNewInconsistencies(LightEngine<?, ?> lightEngine);

    @Invoker("swapSectionMap")
    void salts$swapSectionMap();
}
