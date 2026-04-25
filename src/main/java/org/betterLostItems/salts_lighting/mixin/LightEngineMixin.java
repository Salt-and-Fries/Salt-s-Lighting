package org.betterLostItems.salts_lighting.mixin;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.BlockLightEngine;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import net.minecraft.world.level.lighting.LightEngine;
import org.betterLostItems.salts_lighting.light.CircularBlockLightAccess;
import org.betterLostItems.salts_lighting.light.CircularBucketQueue;
import org.betterLostItems.salts_lighting.light.CircularLightingDebug;
import org.betterLostItems.salts_lighting.light.CircularNeighborStep;
import org.betterLostItems.salts_lighting.light.CircularPreciseLightStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LightEngine.class)
public abstract class LightEngineMixin implements CircularBlockLightAccess {
    @Unique
    private static final int salts$MAX_LIGHT_UPDATES_PER_RUN = Math.max(1, Integer.getInteger("saltsLighting.maxLightUpdatesPerRun", 4096));

    @Unique
    private final LongOpenHashSet salts$circularChangedBlocks = new LongOpenHashSet(64, 0.5F);

    @Unique
    private final LongOpenHashSet salts$circularNodesToCheck = new LongOpenHashSet(512, 0.5F);

    @Unique
    private final LongArrayFIFOQueue salts$circularCheckQueue = new LongArrayFIFOQueue();

    @Unique
    private final LongArrayFIFOQueue salts$circularDecreaseQueue = new LongArrayFIFOQueue();

    @Unique
    private final CircularBucketQueue salts$circularIncreaseQueue = new CircularBucketQueue(CircularNeighborStep.MAX_PRECISE_LEVEL);

    @Unique
    private final Long2IntOpenHashMap salts$circularPendingIncreaseLevels = new Long2IntOpenHashMap(512, 0.5F);

    @Unique
    private CircularPreciseLightStorage salts$circularPreciseStorage;

    @Unique
    private boolean salts$circularStorageDirty;

    @Shadow
    protected LightChunkGetter chunkSource;

    @Shadow
    protected LayerLightSectionStorage<?> storage;

    @Shadow
    protected abstract void checkNode(long blockPos);

    @Shadow
    protected abstract BlockState getState(BlockPos pos);

    @Shadow
    protected abstract int getOpacity(BlockState state);

    @Shadow
    protected abstract boolean shapeOccludes(BlockState state, BlockState otherState, Direction direction);

    @Shadow
    protected abstract void propagateIncrease(long blockPos, long queueEntry, int currentLevel);

    @Shadow
    protected abstract void propagateDecrease(long blockPos, long queueEntry);

    @Shadow
    public abstract void setLightEnabled(ChunkPos pos, boolean lightEnabled);

    @Inject(method = "checkBlock", at = @At("HEAD"), cancellable = true)
    private void salts$checkCircularBlockLight(BlockPos pos, CallbackInfo ci) {
        if ((Object)this instanceof BlockLightEngine) {
            this.salts$circularChangedBlocks.add(pos.asLong());
            this.salts$queueBlockAndNeighbors(pos.asLong());
            ci.cancel();
            return;
        }
    }

    @Inject(method = "runLightUpdates", at = @At("HEAD"), cancellable = true)
    private void salts$runCircularBlockLightUpdates(CallbackInfoReturnable<Integer> cir) {
        if ((Object)this instanceof BlockLightEngine) {
            int updates = 0;
            while (updates < salts$MAX_LIGHT_UPDATES_PER_RUN) {
                if (!this.salts$circularCheckQueue.isEmpty()) {
                    long blockPos = this.salts$circularCheckQueue.dequeueLong();
                    this.salts$circularNodesToCheck.remove(blockPos);
                    this.checkNode(blockPos);
                    updates++;
                    continue;
                }

                if (!this.salts$circularDecreaseQueue.isEmpty()) {
                    long blockPos = this.salts$circularDecreaseQueue.dequeueLong();
                    long preciseLevel = this.salts$circularDecreaseQueue.dequeueLong();
                    this.propagateDecrease(blockPos, preciseLevel);
                    updates++;
                    continue;
                }

                if (!this.salts$circularIncreaseQueue.isEmpty()) {
                    long blockPos = this.salts$circularIncreaseQueue.removeFirstLong();
                    int preciseLevel = this.salts$circularIncreaseQueue.currentLevel();
                    int pendingPreciseLevel = this.salts$circularPendingIncreaseLevels.get(blockPos);
                    updates++;
                    if (pendingPreciseLevel != preciseLevel) {
                        continue;
                    }

                    this.salts$circularPendingIncreaseLevels.remove(blockPos);
                    this.propagateIncrease(blockPos, 0L, preciseLevel);
                    continue;
                }

                break;
            }

            CircularLightingDebug.logRunSummary(
                this.salts$getCircularPreciseStorage(),
                this.salts$circularNodesToCheck,
                this.salts$circularDecreaseQueue,
                this.salts$circularIncreaseQueue
            );
            this.salts$flushCircularLightStorage();
            cir.setReturnValue(updates);
            return;
        }
    }

    @Inject(method = "hasLightWork", at = @At("HEAD"), cancellable = true)
    private void salts$hasCircularBlockLightWork(CallbackInfoReturnable<Boolean> cir) {
        if ((Object)this instanceof BlockLightEngine) {
            cir.setReturnValue(
                ((LayerLightSectionStorageAccessor)this.storage).salts$hasInconsistencies()
                    || !this.salts$circularNodesToCheck.isEmpty()
                    || !this.salts$circularDecreaseQueue.isEmpty()
                    || !this.salts$circularIncreaseQueue.isEmpty()
                    || this.salts$circularStorageDirty
            );
            return;
        }

    }

    @Inject(method = "updateSectionStatus", at = @At("TAIL"))
    private void salts$syncPreciseSectionStatus(net.minecraft.core.SectionPos pos, boolean isEmpty, CallbackInfo ci) {
        if ((Object)this instanceof BlockLightEngine) {
            this.salts$getCircularPreciseStorage().updateSectionStatus(pos.asLong(), isEmpty);
        }
    }

    @Inject(method = "setLightEnabled", at = @At("TAIL"))
    private void salts$dropPreciseChunkCache(ChunkPos pos, boolean lightEnabled, CallbackInfo ci) {
        if (!lightEnabled && this.chunkSource.getLevel() instanceof LevelHeightAccessor heightAccessor) {
            if ((Object)this instanceof BlockLightEngine) {
                this.salts$getCircularPreciseStorage().dropChunkFromMemory(pos, heightAccessor);
            }
        }
    }

    @Unique
    private void salts$queueBlockAndNeighbors(long blockPos) {
        this.salts$enqueueCircularCheck(blockPos);
        if (!(this.chunkSource.getLevel() instanceof LevelHeightAccessor heightAccessor)) {
            return;
        }

        int originX = BlockPos.getX(blockPos);
        int originY = BlockPos.getY(blockPos);
        int originZ = BlockPos.getZ(blockPos);
        for (CircularNeighborStep step : CircularNeighborStep.STEPS) {
            int neighborY = originY + step.offsetY();
            if (heightAccessor.isOutsideBuildHeight(neighborY)) {
                continue;
            }

            this.salts$enqueueCircularCheck(BlockPos.asLong(originX + step.offsetX(), neighborY, originZ + step.offsetZ()));
        }
    }

    @Override
    public LongOpenHashSet salts$getCircularChangedBlocks() {
        return this.salts$circularChangedBlocks;
    }

    @Override
    public LongOpenHashSet salts$getCircularNodesToCheck() {
        return this.salts$circularNodesToCheck;
    }

    @Override
    public LongArrayFIFOQueue salts$getCircularDecreaseQueue() {
        return this.salts$circularDecreaseQueue;
    }

    @Override
    public CircularBucketQueue salts$getCircularIncreaseQueue() {
        return this.salts$circularIncreaseQueue;
    }

    @Override
    public CircularPreciseLightStorage salts$getCircularPreciseStorage() {
        if (this.salts$circularPreciseStorage == null) {
            this.salts$circularPreciseStorage = new CircularPreciseLightStorage(this.chunkSource);
        }

        return this.salts$circularPreciseStorage;
    }

    @Override
    public void salts$enqueueCircularIncrease(long blockPos, int preciseLevel) {
        if (preciseLevel <= 0 || this.salts$circularPendingIncreaseLevels.get(blockPos) >= preciseLevel) {
            return;
        }

        this.salts$circularPendingIncreaseLevels.put(blockPos, preciseLevel);
        this.salts$circularIncreaseQueue.enqueue(blockPos, preciseLevel);
    }

    @Override
    public void salts$enqueueCircularCheck(long blockPos) {
        if (this.salts$circularNodesToCheck.add(blockPos)) {
            this.salts$circularCheckQueue.enqueue(blockPos);
        }
    }

    @Override
    public void salts$enqueueCircularDecrease(long blockPos, int preciseLevel) {
        if (preciseLevel <= 0) {
            return;
        }

        this.salts$circularDecreaseQueue.enqueue(blockPos);
        this.salts$circularDecreaseQueue.enqueue(preciseLevel);
    }

    @Override
    public boolean salts$consumeCircularChangedBlock(long blockPos) {
        return this.salts$circularChangedBlocks.remove(blockPos);
    }

    @Override
    public LightChunkGetter salts$getChunkSource() {
        return this.chunkSource;
    }

    @Override
    public LayerLightSectionStorage<?> salts$getLayerStorage() {
        return this.storage;
    }

    @Override
    public BlockState salts$getLightState(BlockPos pos) {
        return this.getState(pos);
    }

    @Override
    public int salts$getLightOpacity(BlockState state) {
        return this.getOpacity(state);
    }

    @Override
    public boolean salts$shapeOccludes(BlockState state, BlockState otherState, Direction direction) {
        return this.shapeOccludes(state, otherState, direction);
    }

    @Override
    public void salts$setLightEnabled(ChunkPos pos, boolean lightEnabled) {
        this.setLightEnabled(pos, lightEnabled);
    }

    @Override
    public void salts$markCircularStorageDirty() {
        this.salts$circularStorageDirty = true;
    }

    @Unique
    private void salts$flushCircularLightStorage() {
        LayerLightSectionStorageAccessor lightStorage = (LayerLightSectionStorageAccessor)this.storage;
        if (!this.salts$circularStorageDirty && !lightStorage.salts$hasInconsistencies()) {
            return;
        }

        this.salts$circularStorageDirty = false;
        ((LightEngineAccessor)this).salts$clearChunkCache();
        lightStorage.salts$markNewInconsistencies((LightEngine<?, ?>)(Object)this);
        lightStorage.salts$swapSectionMap();
    }
}
