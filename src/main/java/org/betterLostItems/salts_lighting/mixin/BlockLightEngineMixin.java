package org.betterLostItems.salts_lighting.mixin;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunk;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.BlockLightEngine;
import org.betterLostItems.salts_lighting.light.CircularBlockLightAccess;
import org.betterLostItems.salts_lighting.light.CircularChunkLightData;
import org.betterLostItems.salts_lighting.light.CircularLightingDebug;
import org.betterLostItems.salts_lighting.light.CircularNeighborStep;
import org.betterLostItems.salts_lighting.light.CircularPreciseLightStorage;
import org.betterLostItems.salts_lighting.light.CircularSourceVector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockLightEngine.class)
public abstract class BlockLightEngineMixin {
    @Unique
    private final BlockPos.MutableBlockPos salts$neighborPos = new BlockPos.MutableBlockPos();

    @Unique
    private final BlockPos.MutableBlockPos salts$pathPos = new BlockPos.MutableBlockPos();

    @Unique
    private final BlockPos.MutableBlockPos salts$lineOfSightPos = new BlockPos.MutableBlockPos();

    @Unique
    private final int[] salts$localLight = new int[CircularNeighborStep.LOCAL_VOLUME];

    @Unique
    private final int[] salts$localTouchedIndices = new int[CircularNeighborStep.LOCAL_VOLUME];

    @Unique
    private final byte[] salts$localLineOfSight = new byte[CircularNeighborStep.LOCAL_VOLUME];

    @Unique
    private final int[] salts$localLineOfSightTouchedIndices = new int[CircularNeighborStep.LOCAL_VOLUME];

    @Unique
    private int salts$localTouchedCount;

    @Unique
    private int salts$localLineOfSightTouchedCount;

    @Unique
    private final LocalMaxHeap salts$localHeap = new LocalMaxHeap(2048);

    @Unique
    private static final int salts$SHADOW_PENALTY = CircularNeighborStep.LIGHT_SCALE * 2;

    @Shadow
    private BlockPos.MutableBlockPos mutablePos;

    /**
     * @author OpenAI
     * @reason Recompute block light from exact circular fixed-point neighbors instead of vanilla's axial integer solver.
     */
    @Overwrite
    protected void checkNode(long blockPos) {
        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        LayerLightSectionStorageAccessor lightStorage = (LayerLightSectionStorageAccessor)access.salts$getLayerStorage();
        CircularPreciseLightStorage preciseStorage = access.salts$getCircularPreciseStorage();
        boolean directChange = access.salts$consumeCircularChangedBlock(blockPos);
        long sectionPos = SectionPos.blockToSection(blockPos);
        int oldPrecise = preciseStorage.get(blockPos);
        if (!lightStorage.salts$storingLightForSection(sectionPos)) {
            if (oldPrecise > 0) {
                preciseStorage.clear(blockPos);
                this.salts$writeRoundedLight(lightStorage, blockPos, 0);
                access.salts$enqueueCircularDecrease(blockPos, oldPrecise);
            }
            return;
        }

        this.mutablePos.set(blockPos);
        BlockState state = access.salts$getLightState(this.mutablePos);
        int emissionPrecise = this.salts$getEmissionPrecise(blockPos, state, lightStorage);
        long bestLight = this.salts$computeBestLight(blockPos, state, emissionPrecise, preciseStorage, lightStorage);
        int newPrecise = this.salts$unpackBestPrecise(bestLight);
        int newSourceVector = this.salts$unpackBestSourceVector(bestLight);
        CircularLightingDebug.logCheckNode(blockPos, oldPrecise, emissionPrecise, newPrecise);
        if (directChange && newPrecise < oldPrecise) {
            CircularLightingDebug.beginRemovalTrace(blockPos, oldPrecise, newPrecise);
            this.salts$rebuildLocalRegion(blockPos, preciseStorage, lightStorage);
            return;
        }

        if (newPrecise < oldPrecise) {
            CircularLightingDebug.beginRemovalTrace(blockPos, oldPrecise, newPrecise);
            preciseStorage.clear(blockPos);
            this.salts$writeRoundedLight(lightStorage, blockPos, 0);
            access.salts$enqueueCircularDecrease(blockPos, oldPrecise);
            if (newPrecise > 0) {
                access.salts$enqueueCircularCheck(blockPos);
            }
        } else if (newPrecise > oldPrecise) {
            preciseStorage.set(blockPos, newPrecise, newSourceVector);
            this.salts$writeRoundedLight(lightStorage, blockPos, newPrecise);
            access.salts$enqueueCircularIncrease(blockPos, newPrecise);
        } else if (newPrecise > 0 && preciseStorage.getSourceVector(blockPos) != newSourceVector) {
            preciseStorage.set(blockPos, newPrecise, newSourceVector);
        }
    }

    /**
     * @author OpenAI
     * @reason Propagate precise circular block light through all 26 weighted neighbors.
     */
    @Overwrite
    protected void propagateIncrease(long blockPos, long queueEntry, int currentLevel) {
        if (currentLevel <= 0) {
            return;
        }

        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        LayerLightSectionStorageAccessor lightStorage = (LayerLightSectionStorageAccessor)access.salts$getLayerStorage();
        CircularPreciseLightStorage preciseStorage = access.salts$getCircularPreciseStorage();
        long sectionPos = SectionPos.blockToSection(blockPos);
        if (!lightStorage.salts$storingLightForSection(sectionPos)) {
            return;
        }

        int storedLevel = preciseStorage.get(blockPos);
        if (currentLevel < storedLevel) {
            return;
        }

        int sourceVector = preciseStorage.getSourceVector(blockPos);
        if (!CircularSourceVector.isValid(sourceVector)) {
            sourceVector = CircularSourceVector.self();
        }

        if (currentLevel > storedLevel) {
            preciseStorage.set(blockPos, currentLevel, sourceVector);
            this.salts$writeRoundedLight(lightStorage, blockPos, currentLevel);
        }

        int sourceX = BlockPos.getX(blockPos);
        int sourceY = BlockPos.getY(blockPos);
        int sourceZ = BlockPos.getZ(blockPos);
        long dominantSourcePos = CircularSourceVector.unpackSourcePos(blockPos, sourceVector);
        this.mutablePos.set(blockPos);
        BlockState sourceState = access.salts$getLightState(this.mutablePos);
        LevelHeightAccessor heightAccessor = (LevelHeightAccessor)access.salts$getChunkSource().getLevel();

        for (CircularNeighborStep step : CircularNeighborStep.STEPS) {
            int targetY = sourceY + step.offsetY();
            if (heightAccessor.isOutsideBuildHeight(targetY)) {
                continue;
            }

            int targetX = sourceX + step.offsetX();
            int targetZ = sourceZ + step.offsetZ();
            long targetPos = BlockPos.asLong(targetX, targetY, targetZ);
            long targetSectionPos = SectionPos.blockToSection(targetPos);
            if (!lightStorage.salts$storingLightForSection(targetSectionPos)) {
                continue;
            }

            this.salts$neighborPos.set(targetX, targetY, targetZ);
            BlockState targetState = access.salts$getLightState(this.salts$neighborPos);
            if (!this.salts$canPropagate(sourceX, sourceY, sourceZ, sourceState, targetState, step)) {
                continue;
            }

            int propagatedLevel = currentLevel
                - step.stepCost()
                - (access.salts$getLightOpacity(targetState) - 1) * CircularNeighborStep.LIGHT_SCALE
                - this.salts$getShadowPenalty(dominantSourcePos, targetPos);
            if (propagatedLevel <= 0 || propagatedLevel <= preciseStorage.get(targetPos)) {
                continue;
            }

            int propagatedSourceVector = CircularSourceVector.packSourceForBlock(dominantSourcePos, targetPos);
            if (!CircularSourceVector.isValid(propagatedSourceVector)) {
                continue;
            }

            preciseStorage.set(targetPos, propagatedLevel, propagatedSourceVector);
            this.salts$writeRoundedLight(lightStorage, targetPos, propagatedLevel);
            CircularLightingDebug.logIncreaseWrite(blockPos, targetPos, propagatedLevel);
            access.salts$enqueueCircularIncrease(targetPos, propagatedLevel);
        }
    }

    /**
     * @author OpenAI
     * @reason Remove precise circular block light only where the removed contribution was actually responsible.
     */
    @Overwrite
    protected void propagateDecrease(long blockPos, long queueEntry) {
        int removedLevel = (int)queueEntry;
        if (removedLevel <= 0) {
            return;
        }

        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        LayerLightSectionStorageAccessor lightStorage = (LayerLightSectionStorageAccessor)access.salts$getLayerStorage();
        CircularPreciseLightStorage preciseStorage = access.salts$getCircularPreciseStorage();
        int sourceX = BlockPos.getX(blockPos);
        int sourceY = BlockPos.getY(blockPos);
        int sourceZ = BlockPos.getZ(blockPos);
        int sourceVector = preciseStorage.getSourceVector(blockPos);
        long dominantSourcePos = CircularSourceVector.isValid(sourceVector)
            ? CircularSourceVector.unpackSourcePos(blockPos, sourceVector)
            : blockPos;
        LevelHeightAccessor heightAccessor = (LevelHeightAccessor)access.salts$getChunkSource().getLevel();
        int affectedNeighbors = 0;
        int clearedNeighbors = 0;
        int recheckedNeighbors = 0;

        for (CircularNeighborStep step : CircularNeighborStep.STEPS) {
            int targetY = sourceY + step.offsetY();
            if (heightAccessor.isOutsideBuildHeight(targetY)) {
                continue;
            }

            int targetX = sourceX + step.offsetX();
            int targetZ = sourceZ + step.offsetZ();
            long targetPos = BlockPos.asLong(targetX, targetY, targetZ);
            long targetSectionPos = SectionPos.blockToSection(targetPos);
            if (!lightStorage.salts$storingLightForSection(targetSectionPos)) {
                continue;
            }

            int storedLevel = preciseStorage.get(targetPos);
            if (storedLevel <= 0) {
                continue;
            }

            this.salts$neighborPos.set(targetX, targetY, targetZ);
            BlockState targetState = access.salts$getLightState(this.salts$neighborPos);
            int removedContribution = removedLevel
                - step.stepCost()
                - (access.salts$getLightOpacity(targetState) - 1) * CircularNeighborStep.LIGHT_SCALE
                - this.salts$getShadowPenalty(dominantSourcePos, targetPos);
            if (removedContribution <= 0) {
                continue;
            }

            affectedNeighbors++;
            access.salts$enqueueCircularCheck(targetPos);
            recheckedNeighbors++;
            if (storedLevel > removedContribution) {
                continue;
            }

            preciseStorage.clear(targetPos);
            this.salts$writeRoundedLight(lightStorage, targetPos, 0);
            access.salts$enqueueCircularDecrease(targetPos, storedLevel);
            access.salts$enqueueCircularCheck(targetPos);
            clearedNeighbors++;
        }

        CircularLightingDebug.logDecreaseSummary(blockPos, removedLevel, affectedNeighbors, clearedNeighbors, recheckedNeighbors);
    }

    /**
     * @author OpenAI
     * @reason Load or rebuild precise circular chunk light and keep vanilla light packets/storage in sync.
     */
    @Overwrite
    public void propagateLightSources(ChunkPos pos) {
        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        access.salts$setLightEnabled(pos, true);

        LightChunkGetter chunkSource = access.salts$getChunkSource();
        LightChunk lightChunk = chunkSource.getChunkForLighting(pos.x(), pos.z());
        if (!(lightChunk instanceof ChunkAccess chunkAccess)) {
            return;
        }

        LayerLightSectionStorageAccessor lightStorage = (LayerLightSectionStorageAccessor)access.salts$getLayerStorage();
        CircularPreciseLightStorage preciseStorage = access.salts$getCircularPreciseStorage();
        LevelHeightAccessor heightAccessor = chunkAccess;
        preciseStorage.dropChunkFromMemory(pos, heightAccessor);

        CircularChunkLightData cachedData = preciseStorage.getValidChunkData(pos);
        if (cachedData != null) {
            this.salts$hydrateChunkFromCache(pos, cachedData, lightStorage, heightAccessor);
        } else {
            preciseStorage.prepareChunkForRebuild(pos, heightAccessor);
            this.salts$clearVanillaChunkLight(pos, lightStorage, heightAccessor);
            preciseStorage.markChunkBuilt(pos);
            this.salts$enqueueReachableSourcesForChunk(pos, lightStorage, heightAccessor);
        }

        chunkAccess.findBlockLightSources((sourcePos, state) -> {
            int emissionPrecise = this.salts$getEmissionPrecise(sourcePos.asLong(), state, lightStorage);
            if (emissionPrecise > 0) {
                preciseStorage.set(sourcePos.asLong(), emissionPrecise, CircularSourceVector.self());
                this.salts$writeRoundedLight(lightStorage, sourcePos.asLong(), emissionPrecise);
                access.salts$enqueueCircularIncrease(sourcePos.asLong(), emissionPrecise);
            }
        });
    }

    @Unique
    private int salts$getEmissionPrecise(long blockPos, BlockState state, LayerLightSectionStorageAccessor lightStorage) {
        int emission = state.getLightEmission();
        return emission > 0 && lightStorage.salts$lightOnInSection(SectionPos.blockToSection(blockPos))
            ? emission * CircularNeighborStep.LIGHT_SCALE
            : 0;
    }

    @Unique
    private long salts$packBestLight(int preciseLevel, int sourceVector) {
        return ((long)preciseLevel << 32) | (sourceVector & 0xFFFFFFFFL);
    }

    @Unique
    private int salts$unpackBestPrecise(long packedLight) {
        return (int)(packedLight >>> 32);
    }

    @Unique
    private int salts$unpackBestSourceVector(long packedLight) {
        return (int)packedLight;
    }

    @Unique
    private long salts$computeBestLight(
        long blockPos,
        BlockState state,
        int emissionPrecise,
        CircularPreciseLightStorage preciseStorage,
        LayerLightSectionStorageAccessor lightStorage
    ) {
        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        int bestLevel = emissionPrecise;
        int bestSourceVector = emissionPrecise > 0 ? CircularSourceVector.self() : CircularSourceVector.INVALID;
        int targetX = BlockPos.getX(blockPos);
        int targetY = BlockPos.getY(blockPos);
        int targetZ = BlockPos.getZ(blockPos);
        int opacityPenalty = (access.salts$getLightOpacity(state) - 1) * CircularNeighborStep.LIGHT_SCALE;

        for (CircularNeighborStep step : CircularNeighborStep.STEPS) {
            int sourceX = targetX - step.offsetX();
            int sourceY = targetY - step.offsetY();
            int sourceZ = targetZ - step.offsetZ();
            long sourcePos = BlockPos.asLong(sourceX, sourceY, sourceZ);
            if (!lightStorage.salts$storingLightForSection(SectionPos.blockToSection(sourcePos))) {
                continue;
            }

            int sourcePrecise = preciseStorage.get(sourcePos);
            if (sourcePrecise <= 0) {
                continue;
            }

            int sourceVector = preciseStorage.getSourceVector(sourcePos);
            if (!CircularSourceVector.isValid(sourceVector)) {
                continue;
            }

            long dominantSourcePos = CircularSourceVector.unpackSourcePos(sourcePos, sourceVector);
            this.salts$neighborPos.set(sourceX, sourceY, sourceZ);
            BlockState sourceState = access.salts$getLightState(this.salts$neighborPos);
            if (!this.salts$canPropagate(sourceX, sourceY, sourceZ, sourceState, state, step)) {
                continue;
            }

            int candidateSourceVector = CircularSourceVector.packSourceForBlock(dominantSourcePos, blockPos);
            if (!CircularSourceVector.isValid(candidateSourceVector)) {
                continue;
            }

            int propagatedLevel = sourcePrecise
                - step.stepCost()
                - opacityPenalty
                - this.salts$getShadowPenalty(dominantSourcePos, blockPos);
            if (propagatedLevel > bestLevel) {
                bestLevel = propagatedLevel;
                bestSourceVector = candidateSourceVector;
            }
        }

        return this.salts$packBestLight(Math.max(bestLevel, 0), bestSourceVector);
    }

    @Unique
    private int salts$getShadowPenalty(long sourcePos, long targetPos) {
        return this.salts$hasLineOfSight(sourcePos, targetPos) ? 0 : salts$SHADOW_PENALTY;
    }

    @Unique
    private int salts$getCachedLocalShadowPenalty(long sourcePos, long targetPos, int localIndex) {
        byte cachedLineOfSight = this.salts$localLineOfSight[localIndex];
        if (cachedLineOfSight == 0) {
            cachedLineOfSight = (byte)(this.salts$hasLineOfSight(sourcePos, targetPos) ? 1 : 2);
            this.salts$localLineOfSight[localIndex] = cachedLineOfSight;
            this.salts$localLineOfSightTouchedIndices[this.salts$localLineOfSightTouchedCount++] = localIndex;
        }

        return cachedLineOfSight == 1 ? 0 : salts$SHADOW_PENALTY;
    }

    @Unique
    private boolean salts$hasLineOfSight(long sourcePos, long targetPos) {
        if (sourcePos == targetPos) {
            return true;
        }

        int sourceX = BlockPos.getX(sourcePos);
        int sourceY = BlockPos.getY(sourcePos);
        int sourceZ = BlockPos.getZ(sourcePos);
        int targetX = BlockPos.getX(targetPos);
        int targetY = BlockPos.getY(targetPos);
        int targetZ = BlockPos.getZ(targetPos);
        int deltaX = targetX - sourceX;
        int deltaY = targetY - sourceY;
        int deltaZ = targetZ - sourceZ;
        int steps = Math.max(Math.max(Math.abs(deltaX), Math.abs(deltaY)), Math.abs(deltaZ));
        if (steps <= 1) {
            return true;
        }

        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        double x = sourceX + 0.5D;
        double y = sourceY + 0.5D;
        double z = sourceZ + 0.5D;
        double stepX = deltaX / (double)steps;
        double stepY = deltaY / (double)steps;
        double stepZ = deltaZ / (double)steps;

        for (int i = 1; i < steps; i++) {
            x += stepX;
            y += stepY;
            z += stepZ;
            int blockX = (int)Math.floor(x);
            int blockY = (int)Math.floor(y);
            int blockZ = (int)Math.floor(z);
            if ((blockX == sourceX && blockY == sourceY && blockZ == sourceZ)
                || (blockX == targetX && blockY == targetY && blockZ == targetZ)) {
                continue;
            }

            this.salts$lineOfSightPos.set(blockX, blockY, blockZ);
            if (access.salts$getLightOpacity(access.salts$getLightState(this.salts$lineOfSightPos)) > 1) {
                return false;
            }
        }

        return true;
    }

    @Unique
    private void salts$writeRoundedLight(LayerLightSectionStorageAccessor lightStorage, long blockPos, int preciseLevel) {
        long sectionPos = SectionPos.blockToSection(blockPos);
        if (!lightStorage.salts$storingLightForSection(sectionPos)) {
            return;
        }

        int roundedLevel = Math.min(CircularNeighborStep.MAX_VANILLA_LEVEL, Math.max(0, (preciseLevel + CircularNeighborStep.LIGHT_SCALE / 2) / CircularNeighborStep.LIGHT_SCALE));
        if (lightStorage.salts$getStoredLevel(blockPos) == roundedLevel) {
            return;
        }

        lightStorage.salts$setStoredLevel(blockPos, roundedLevel);
        ((CircularBlockLightAccess)this).salts$markCircularStorageDirty();
    }

    @Unique
    private void salts$clearVanillaChunkLight(ChunkPos chunkPos, LayerLightSectionStorageAccessor lightStorage, LevelHeightAccessor heightAccessor) {
        for (int sectionY = heightAccessor.getMinSectionY(); sectionY <= heightAccessor.getMaxSectionY(); sectionY++) {
            long sectionPos = SectionPos.asLong(chunkPos.x(), sectionY, chunkPos.z());
            if (!lightStorage.salts$storingLightForSection(sectionPos)) {
                continue;
            }

            DataLayer dataLayer = lightStorage.salts$getDataLayerToWrite(sectionPos);
            if (dataLayer == null) {
                continue;
            }

            if (!dataLayer.isEmpty()) {
                dataLayer.fill(0);
                this.salts$markSectionAndNeighborsAsAffected(lightStorage, sectionPos);
            }
        }
    }

    @Unique
    private void salts$hydrateChunkFromCache(
        ChunkPos chunkPos,
        CircularChunkLightData chunkLightData,
        LayerLightSectionStorageAccessor lightStorage,
        LevelHeightAccessor heightAccessor
    ) {
        for (int sectionY = heightAccessor.getMinSectionY(); sectionY <= heightAccessor.getMaxSectionY(); sectionY++) {
            long sectionPos = SectionPos.asLong(chunkPos.x(), sectionY, chunkPos.z());
            if (!lightStorage.salts$storingLightForSection(sectionPos)) {
                continue;
            }

            DataLayer dataLayer = lightStorage.salts$getDataLayerToWrite(sectionPos);
            if (dataLayer == null) {
                continue;
            }

            boolean changed = false;
            short[] levels = chunkLightData.getSection(sectionY);
            if (levels == null) {
                if (!dataLayer.isEmpty()) {
                    dataLayer.fill(0);
                    changed = true;
                }
            } else {
                for (int localIndex = 0; localIndex < levels.length; localIndex++) {
                    int localX = localIndex & 15;
                    int localY = (localIndex >> 8) & 15;
                    int localZ = (localIndex >> 4) & 15;
                    int preciseLevel = Short.toUnsignedInt(levels[localIndex]);
                    int roundedLevel = preciseLevel > 0 ? this.salts$roundPreciseLevel(preciseLevel) : 0;
                    if (dataLayer.get(localX, localY, localZ) == roundedLevel) {
                        continue;
                    }

                    dataLayer.set(localX, localY, localZ, roundedLevel);
                    changed = true;
                }
            }

            if (changed) {
                this.salts$markSectionAndNeighborsAsAffected(lightStorage, sectionPos);
            }
        }
    }

    @Unique
    private void salts$markSectionAndNeighborsAsAffected(LayerLightSectionStorageAccessor lightStorage, long sectionPos) {
        lightStorage.salts$markSectionAndNeighborsAsAffected(sectionPos);
        ((CircularBlockLightAccess)this).salts$markCircularStorageDirty();
    }

    @Unique
    private void salts$rebuildChunkLight(
        ChunkPos chunkPos,
        CircularPreciseLightStorage preciseStorage,
        LayerLightSectionStorageAccessor lightStorage,
        LevelHeightAccessor heightAccessor
    ) {
        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        LightChunkGetter chunkSource = access.salts$getChunkSource();
        int minX = chunkPos.getMinBlockX();
        int maxX = chunkPos.getMaxBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int maxZ = chunkPos.getMaxBlockZ();
        int minY = heightAccessor.getMinY();
        int maxY = heightAccessor.getMaxY();

        for (int scanChunkX = chunkPos.x() - 1; scanChunkX <= chunkPos.x() + 1; scanChunkX++) {
            for (int scanChunkZ = chunkPos.z() - 1; scanChunkZ <= chunkPos.z() + 1; scanChunkZ++) {
                LightChunk sourceChunk = chunkSource.getChunkForLighting(scanChunkX, scanChunkZ);
                if (sourceChunk == null) {
                    continue;
                }

                sourceChunk.findBlockLightSources((sourcePos, state) -> {
                    int emissionPrecise = state.getLightEmission() * CircularNeighborStep.LIGHT_SCALE;
                    if (emissionPrecise <= 0 || !this.salts$sourceCanReachChunk(sourcePos, minX, maxX, minY, maxY, minZ, maxZ)) {
                        return;
                    }

                    this.salts$propagateSourceIntoChunk(
                        sourcePos.asLong(),
                        emissionPrecise,
                        minX,
                        maxX,
                        minY,
                        maxY,
                        minZ,
                        maxZ,
                        preciseStorage,
                        lightStorage,
                        heightAccessor
                    );
                });
            }
        }
    }

    @Unique
    private void salts$enqueueReachableSourcesForChunk(
        ChunkPos chunkPos,
        LayerLightSectionStorageAccessor lightStorage,
        LevelHeightAccessor heightAccessor
    ) {
        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        LightChunkGetter chunkSource = access.salts$getChunkSource();
        int minX = chunkPos.getMinBlockX();
        int maxX = chunkPos.getMaxBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int maxZ = chunkPos.getMaxBlockZ();
        int minY = heightAccessor.getMinY();
        int maxY = heightAccessor.getMaxY();

        for (int scanChunkX = chunkPos.x() - 1; scanChunkX <= chunkPos.x() + 1; scanChunkX++) {
            for (int scanChunkZ = chunkPos.z() - 1; scanChunkZ <= chunkPos.z() + 1; scanChunkZ++) {
                if (scanChunkX == chunkPos.x() && scanChunkZ == chunkPos.z()) {
                    continue;
                }

                LightChunk sourceChunk = chunkSource.getChunkForLighting(scanChunkX, scanChunkZ);
                if (sourceChunk == null) {
                    continue;
                }

                sourceChunk.findBlockLightSources((sourcePos, state) -> {
                    int emissionPrecise = this.salts$getEmissionPrecise(sourcePos.asLong(), state, lightStorage);
                    if (emissionPrecise > 0 && this.salts$sourceCanReachChunk(sourcePos, minX, maxX, minY, maxY, minZ, maxZ)) {
                        access.salts$getCircularPreciseStorage().set(sourcePos.asLong(), emissionPrecise, CircularSourceVector.self());
                        this.salts$writeRoundedLight(lightStorage, sourcePos.asLong(), emissionPrecise);
                        access.salts$enqueueCircularIncrease(sourcePos.asLong(), emissionPrecise);
                    }
                });
            }
        }
    }

    @Unique
    private void salts$rebuildLocalRegion(
        long centerPos,
        CircularPreciseLightStorage preciseStorage,
        LayerLightSectionStorageAccessor lightStorage
    ) {
        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        if (!(access.salts$getChunkSource().getLevel() instanceof LevelHeightAccessor heightAccessor)) {
            return;
        }

        int radius = CircularNeighborStep.LIGHT_RADIUS;
        int scanRadius = radius + CircularNeighborStep.LIGHT_RADIUS;
        int centerX = BlockPos.getX(centerPos);
        int centerY = BlockPos.getY(centerPos);
        int centerZ = BlockPos.getZ(centerPos);
        int minX = centerX - radius;
        int maxX = centerX + radius;
        int minY = Math.max(heightAccessor.getMinY(), centerY - radius);
        int maxY = Math.min(heightAccessor.getMaxY(), centerY + radius);
        int minZ = centerZ - radius;
        int maxZ = centerZ + radius;
        LongOpenHashSet touchedSections = new LongOpenHashSet();

        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    long blockPos = BlockPos.asLong(x, y, z);
                    long sectionPos = SectionPos.blockToSection(blockPos);
                    if (!lightStorage.salts$storingLightForSection(sectionPos)) {
                        continue;
                    }

                    if (preciseStorage.get(blockPos) > 0) {
                        preciseStorage.clear(blockPos);
                    }

                    if (lightStorage.salts$getStoredLevel(blockPos) != 0) {
                        lightStorage.salts$setStoredLevel(blockPos, 0);
                        access.salts$markCircularStorageDirty();
                        touchedSections.add(sectionPos);
                    }
                }
            }
        }

        for (long touchedSection : touchedSections) {
            this.salts$markSectionAndNeighborsAsAffected(lightStorage, touchedSection);
        }

        int scanMinChunkX = SectionPos.blockToSectionCoord(centerX - scanRadius);
        int scanMaxChunkX = SectionPos.blockToSectionCoord(centerX + scanRadius);
        int scanMinChunkZ = SectionPos.blockToSectionCoord(centerZ - scanRadius);
        int scanMaxChunkZ = SectionPos.blockToSectionCoord(centerZ + scanRadius);
        LightChunkGetter chunkSource = access.salts$getChunkSource();

        for (int chunkX = scanMinChunkX; chunkX <= scanMaxChunkX; chunkX++) {
            for (int chunkZ = scanMinChunkZ; chunkZ <= scanMaxChunkZ; chunkZ++) {
                LightChunk sourceChunk = chunkSource.getChunkForLighting(chunkX, chunkZ);
                if (sourceChunk == null) {
                    continue;
                }

                sourceChunk.findBlockLightSources((sourcePos, state) -> {
                    int emissionPrecise = this.salts$getEmissionPrecise(sourcePos.asLong(), state, lightStorage);
                    if (emissionPrecise > 0 && this.salts$sourceCanReachChunk(sourcePos, minX, maxX, minY, maxY, minZ, maxZ)) {
                        preciseStorage.set(sourcePos.asLong(), emissionPrecise, CircularSourceVector.self());
                        this.salts$writeRoundedLight(lightStorage, sourcePos.asLong(), emissionPrecise);
                        access.salts$enqueueCircularIncrease(sourcePos.asLong(), emissionPrecise);
                    }
                });
            }
        }
    }

    @Unique
    private boolean salts$sourceCanReachChunk(BlockPos sourcePos, int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        return sourcePos.getX() + CircularNeighborStep.LIGHT_RADIUS >= minX
            && sourcePos.getX() - CircularNeighborStep.LIGHT_RADIUS <= maxX
            && sourcePos.getY() + CircularNeighborStep.LIGHT_RADIUS >= minY
            && sourcePos.getY() - CircularNeighborStep.LIGHT_RADIUS <= maxY
            && sourcePos.getZ() + CircularNeighborStep.LIGHT_RADIUS >= minZ
            && sourcePos.getZ() - CircularNeighborStep.LIGHT_RADIUS <= maxZ;
    }

    @Unique
    private void salts$propagateSourceIntoChunk(
        long sourcePos,
        int emissionPrecise,
        int minX,
        int maxX,
        int minY,
        int maxY,
        int minZ,
        int maxZ,
        CircularPreciseLightStorage preciseStorage,
        LayerLightSectionStorageAccessor lightStorage,
        LevelHeightAccessor heightAccessor
    ) {
        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        int sourceX = BlockPos.getX(sourcePos);
        int sourceY = BlockPos.getY(sourcePos);
        int sourceZ = BlockPos.getZ(sourcePos);
        if (heightAccessor.isOutsideBuildHeight(sourceY)) {
            return;
        }

        this.salts$localHeap.clear();
        int sourceIndex = this.salts$localIndex(CircularNeighborStep.LIGHT_RADIUS, CircularNeighborStep.LIGHT_RADIUS, CircularNeighborStep.LIGHT_RADIUS);
        this.salts$localLight[sourceIndex] = emissionPrecise;
        this.salts$localTouchedIndices[this.salts$localTouchedCount++] = sourceIndex;
        this.salts$localHeap.push(emissionPrecise, sourceIndex);

        while (!this.salts$localHeap.isEmpty()) {
            long heapEntry = this.salts$localHeap.pop();
            int currentLevel = (int)(heapEntry >>> 32);
            int localIndex = (int)heapEntry;
            if (currentLevel != this.salts$localLight[localIndex]) {
                continue;
            }

            int localZ = localIndex / CircularNeighborStep.LOCAL_AREA;
            int remainder = localIndex - localZ * CircularNeighborStep.LOCAL_AREA;
            int localY = remainder / CircularNeighborStep.LOCAL_SIZE;
            int localX = remainder - localY * CircularNeighborStep.LOCAL_SIZE;

            int worldX = sourceX + localX - CircularNeighborStep.LIGHT_RADIUS;
            int worldY = sourceY + localY - CircularNeighborStep.LIGHT_RADIUS;
            int worldZ = sourceZ + localZ - CircularNeighborStep.LIGHT_RADIUS;
            this.mutablePos.set(worldX, worldY, worldZ);
            BlockState currentState = access.salts$getLightState(this.mutablePos);

            for (CircularNeighborStep step : CircularNeighborStep.STEPS) {
                int targetLocalX = localX + step.offsetX();
                int targetLocalY = localY + step.offsetY();
                int targetLocalZ = localZ + step.offsetZ();
                if (targetLocalX < 0 || targetLocalX >= CircularNeighborStep.LOCAL_SIZE
                    || targetLocalY < 0 || targetLocalY >= CircularNeighborStep.LOCAL_SIZE
                    || targetLocalZ < 0 || targetLocalZ >= CircularNeighborStep.LOCAL_SIZE) {
                    continue;
                }

                int targetWorldY = sourceY + targetLocalY - CircularNeighborStep.LIGHT_RADIUS;
                if (heightAccessor.isOutsideBuildHeight(targetWorldY)) {
                    continue;
                }

                int targetWorldX = sourceX + targetLocalX - CircularNeighborStep.LIGHT_RADIUS;
                int targetWorldZ = sourceZ + targetLocalZ - CircularNeighborStep.LIGHT_RADIUS;
                long targetPos = BlockPos.asLong(targetWorldX, targetWorldY, targetWorldZ);
                if (!lightStorage.salts$storingLightForSection(SectionPos.blockToSection(targetPos))) {
                    continue;
                }

                this.salts$neighborPos.set(targetWorldX, targetWorldY, targetWorldZ);
                BlockState targetState = access.salts$getLightState(this.salts$neighborPos);
                if (!this.salts$canPropagate(worldX, worldY, worldZ, currentState, targetState, step)) {
                    continue;
                }

                int targetIndex = this.salts$localIndex(targetLocalX, targetLocalY, targetLocalZ);
                int propagatedLevel = currentLevel
                    - step.stepCost()
                    - (access.salts$getLightOpacity(targetState) - 1) * CircularNeighborStep.LIGHT_SCALE
                    - this.salts$getCachedLocalShadowPenalty(sourcePos, targetPos, targetIndex);
                if (propagatedLevel <= 0) {
                    continue;
                }

                if (propagatedLevel <= this.salts$localLight[targetIndex]) {
                    continue;
                }

                if (this.salts$localLight[targetIndex] == 0) {
                    this.salts$localTouchedIndices[this.salts$localTouchedCount++] = targetIndex;
                }

                this.salts$localLight[targetIndex] = propagatedLevel;
                this.salts$localHeap.push(propagatedLevel, targetIndex);
            }
        }

        for (int i = 0; i < this.salts$localTouchedCount; i++) {
            int touchedIndex = this.salts$localTouchedIndices[i];
            int preciseLevel = this.salts$localLight[touchedIndex];
            this.salts$localLight[touchedIndex] = 0;
            if (preciseLevel <= 0) {
                continue;
            }

            int localZ = touchedIndex / CircularNeighborStep.LOCAL_AREA;
            int remainder = touchedIndex - localZ * CircularNeighborStep.LOCAL_AREA;
            int localY = remainder / CircularNeighborStep.LOCAL_SIZE;
            int localX = remainder - localY * CircularNeighborStep.LOCAL_SIZE;

            int worldX = sourceX + localX - CircularNeighborStep.LIGHT_RADIUS;
            int worldY = sourceY + localY - CircularNeighborStep.LIGHT_RADIUS;
            int worldZ = sourceZ + localZ - CircularNeighborStep.LIGHT_RADIUS;
            if (worldX < minX || worldX > maxX || worldY < minY || worldY > maxY || worldZ < minZ || worldZ > maxZ) {
                continue;
            }

            long blockPos = BlockPos.asLong(worldX, worldY, worldZ);
            if (preciseLevel > preciseStorage.get(blockPos)) {
                preciseStorage.set(blockPos, preciseLevel, CircularSourceVector.packSourceForBlock(sourcePos, blockPos));
                this.salts$writeRoundedLight(lightStorage, blockPos, preciseLevel);
            }
        }

        this.salts$localTouchedCount = 0;
        for (int i = 0; i < this.salts$localLineOfSightTouchedCount; i++) {
            this.salts$localLineOfSight[this.salts$localLineOfSightTouchedIndices[i]] = 0;
        }
        this.salts$localLineOfSightTouchedCount = 0;
    }

    @Unique
    private boolean salts$canPropagate(
        int sourceX,
        int sourceY,
        int sourceZ,
        BlockState sourceState,
        BlockState targetState,
        CircularNeighborStep step
    ) {
        for (Direction[] axisOrder : step.axisOrders()) {
            if (this.salts$canPropagateAlongPath(sourceX, sourceY, sourceZ, sourceState, targetState, axisOrder)) {
                return true;
            }
        }

        return false;
    }

    @Unique
    private boolean salts$canPropagateAlongPath(
        int sourceX,
        int sourceY,
        int sourceZ,
        BlockState sourceState,
        BlockState targetState,
        Direction[] axisOrder
    ) {
        CircularBlockLightAccess access = (CircularBlockLightAccess)this;
        this.salts$pathPos.set(sourceX, sourceY, sourceZ);
        BlockState previousState = sourceState;

        for (int i = 0; i < axisOrder.length - 1; i++) {
            Direction direction = axisOrder[i];
            this.salts$pathPos.move(direction);
            BlockState nextState = access.salts$getLightState(this.salts$pathPos);
            if (access.salts$shapeOccludes(previousState, nextState, direction)) {
                return false;
            }
            if (access.salts$getLightOpacity(nextState) >= CircularNeighborStep.MAX_VANILLA_LEVEL) {
                return false;
            }

            previousState = nextState;
        }

        Direction finalDirection = axisOrder[axisOrder.length - 1];
        return !access.salts$shapeOccludes(previousState, targetState, finalDirection);
    }

    @Unique
    private int salts$roundPreciseLevel(int preciseLevel) {
        return Math.min(CircularNeighborStep.MAX_VANILLA_LEVEL, Math.max(0, (preciseLevel + CircularNeighborStep.LIGHT_SCALE / 2) / CircularNeighborStep.LIGHT_SCALE));
    }

    @Unique
    private int salts$localIndex(int localX, int localY, int localZ) {
        return localX + localY * CircularNeighborStep.LOCAL_SIZE + localZ * CircularNeighborStep.LOCAL_AREA;
    }

    @Unique
    private static final class LocalMaxHeap {
        private long[] heap;
        private int size;

        private LocalMaxHeap(int initialCapacity) {
            this.heap = new long[Math.max(1, initialCapacity)];
        }

        private void clear() {
            this.size = 0;
        }

        private boolean isEmpty() {
            return this.size == 0;
        }

        private void push(int lightLevel, int localIndex) {
            if (this.size >= this.heap.length) {
                long[] grownHeap = new long[this.heap.length * 2];
                System.arraycopy(this.heap, 0, grownHeap, 0, this.heap.length);
                this.heap = grownHeap;
            }

            long entry = ((long)lightLevel << 32) | (localIndex & 0xFFFFFFFFL);
            int insertIndex = this.size++;
            while (insertIndex > 0) {
                int parentIndex = (insertIndex - 1) >>> 1;
                if (this.heap[parentIndex] >= entry) {
                    break;
                }

                this.heap[insertIndex] = this.heap[parentIndex];
                insertIndex = parentIndex;
            }

            this.heap[insertIndex] = entry;
        }

        private long pop() {
            long result = this.heap[0];
            long lastEntry = this.heap[--this.size];
            int index = 0;

            while (true) {
                int leftChild = (index << 1) + 1;
                if (leftChild >= this.size) {
                    break;
                }

                int rightChild = leftChild + 1;
                int largerChild = rightChild < this.size && this.heap[rightChild] > this.heap[leftChild] ? rightChild : leftChild;
                if (this.heap[largerChild] <= lastEntry) {
                    break;
                }

                this.heap[index] = this.heap[largerChild];
                index = largerChild;
            }

            if (this.size > 0) {
                this.heap[index] = lastEntry;
            }

            return result;
        }
    }
}
