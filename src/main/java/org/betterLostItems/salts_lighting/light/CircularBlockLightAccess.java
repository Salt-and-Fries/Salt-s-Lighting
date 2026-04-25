package org.betterLostItems.salts_lighting.light;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;

public interface CircularBlockLightAccess {
    LongOpenHashSet salts$getCircularChangedBlocks();

    LongOpenHashSet salts$getCircularNodesToCheck();

    LongArrayFIFOQueue salts$getCircularDecreaseQueue();

    CircularBucketQueue salts$getCircularIncreaseQueue();

    CircularPreciseLightStorage salts$getCircularPreciseStorage();

    void salts$enqueueCircularIncrease(long blockPos, int preciseLevel);

    void salts$enqueueCircularCheck(long blockPos);

    void salts$enqueueCircularDecrease(long blockPos, int preciseLevel);

    void salts$markCircularStorageDirty();

    boolean salts$consumeCircularChangedBlock(long blockPos);

    LightChunkGetter salts$getChunkSource();

    LayerLightSectionStorage<?> salts$getLayerStorage();

    BlockState salts$getLightState(BlockPos pos);

    int salts$getLightOpacity(BlockState state);

    boolean salts$shapeOccludes(BlockState state, BlockState otherState, Direction direction);

    void salts$setLightEnabled(ChunkPos pos, boolean lightEnabled);
}
