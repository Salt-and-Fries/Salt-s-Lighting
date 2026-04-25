package org.betterLostItems.salts_lighting.light;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LightChunk;
import net.minecraft.world.level.chunk.LightChunkGetter;
import org.betterLostItems.salts_lighting.Salts_lighting;
import org.jetbrains.annotations.Nullable;

public final class CircularPreciseLightStorage {
    // ThreadedLevelLightEngine invokes several light/storage callbacks on worker threads.
    // Avoid calling chunk.markUnsaved() from this class or vanilla's unsaved-chunk set can be corrupted.
    private final LightChunkGetter chunkSource;
    private final Long2ObjectOpenHashMap<SectionHandle> sectionCache = new Long2ObjectOpenHashMap<>();

    public CircularPreciseLightStorage(LightChunkGetter chunkSource) {
        this.chunkSource = chunkSource;
    }

    public int get(long blockPos) {
        SectionHandle sectionHandle = this.resolveSection(SectionPos.blockToSection(blockPos), false);
        if (sectionHandle == null) {
            return 0;
        }

        return Short.toUnsignedInt(sectionHandle.levels[indexInSection(blockPos)]);
    }

    public void set(long blockPos, int preciseLevel) {
        this.set(blockPos, preciseLevel, CircularSourceVector.self());
    }

    public int getSourceVector(long blockPos) {
        SectionHandle sectionHandle = this.resolveSection(SectionPos.blockToSection(blockPos), false);
        if (sectionHandle == null) {
            return CircularSourceVector.INVALID;
        }

        return Short.toUnsignedInt(sectionHandle.sourceVectors[indexInSection(blockPos)]);
    }

    public void set(long blockPos, int preciseLevel, int sourceVector) {
        if (preciseLevel <= 0) {
            this.clear(blockPos);
            return;
        }

        long sectionPos = SectionPos.blockToSection(blockPos);
        SectionHandle sectionHandle = this.resolveSection(sectionPos, true);
        if (sectionHandle == null) {
            return;
        }

        int localIndex = indexInSection(blockPos);
        int previousLevel = Short.toUnsignedInt(sectionHandle.levels[localIndex]);
        int previousSourceVector = Short.toUnsignedInt(sectionHandle.sourceVectors[localIndex]);
        if (previousLevel == preciseLevel && previousSourceVector == sourceVector) {
            return;
        }

        sectionHandle.levels[localIndex] = (short)preciseLevel;
        sectionHandle.sourceVectors[localIndex] = (short)sourceVector;
        if (previousLevel == 0) {
            sectionHandle.nonZeroCount++;
        }
    }

    public void clear(long blockPos) {
        long sectionPos = SectionPos.blockToSection(blockPos);
        SectionHandle sectionHandle = this.resolveSection(sectionPos, false);
        if (sectionHandle == null) {
            return;
        }

        int localIndex = indexInSection(blockPos);
        if (sectionHandle.levels[localIndex] == 0) {
            return;
        }

        sectionHandle.levels[localIndex] = 0;
        sectionHandle.sourceVectors[localIndex] = (short)CircularSourceVector.INVALID;
        sectionHandle.nonZeroCount--;

        if (sectionHandle.nonZeroCount <= 0) {
            sectionHandle.data.removeSection(sectionHandle.sectionY);
            this.sectionCache.remove(sectionPos);
        }
    }

    public void updateSectionStatus(long sectionPos, boolean isEmpty) {
        if (isEmpty) {
            this.clearSectionData(sectionPos);
        } else {
            this.sectionCache.remove(sectionPos);
        }
    }

    public void dropChunkFromMemory(ChunkPos chunkPos, LevelHeightAccessor heightAccessor) {
        for (int sectionY = heightAccessor.getMinSectionY(); sectionY <= heightAccessor.getMaxSectionY(); sectionY++) {
            this.sectionCache.remove(SectionPos.asLong(chunkPos.x(), sectionY, chunkPos.z()));
        }
    }

    public void prepareChunkForRebuild(ChunkPos chunkPos, LevelHeightAccessor heightAccessor) {
        ChunkAccess chunk = this.getChunkAccess(chunkPos.x(), chunkPos.z());
        if (chunk == null) {
            return;
        }

        CircularChunkLightData data = ((AttachmentTarget)chunk).getAttachedOrCreate(Salts_lighting.CIRCULAR_LIGHT_DATA);
        data.prepareForRebuild();
        this.dropChunkFromMemory(chunkPos, heightAccessor);
    }

    public void markChunkBuilt(ChunkPos chunkPos) {
        ChunkAccess chunk = this.getChunkAccess(chunkPos.x(), chunkPos.z());
        if (chunk == null) {
            return;
        }

        CircularChunkLightData data = ((AttachmentTarget)chunk).getAttachedOrCreate(Salts_lighting.CIRCULAR_LIGHT_DATA);
        if (!data.hasValidCache()) {
            data.markBuilt();
        }
    }

    @Nullable
    public CircularChunkLightData getValidChunkData(ChunkPos chunkPos) {
        ChunkAccess chunk = this.getChunkAccess(chunkPos.x(), chunkPos.z());
        if (chunk == null) {
            return null;
        }

        CircularChunkLightData data = ((AttachmentTarget)chunk).getAttached(Salts_lighting.CIRCULAR_LIGHT_DATA);
        return data != null && data.hasValidCache() ? data : null;
    }

    private void clearSectionData(long sectionPos) {
        this.sectionCache.remove(sectionPos);

        ChunkAccess chunk = this.getChunkAccess(SectionPos.x(sectionPos), SectionPos.z(sectionPos));
        if (chunk == null) {
            return;
        }

        CircularChunkLightData data = ((AttachmentTarget)chunk).getAttached(Salts_lighting.CIRCULAR_LIGHT_DATA);
        if (data == null) {
            return;
        }

        data.removeSection(SectionPos.y(sectionPos));
    }

    @Nullable
    private SectionHandle resolveSection(long sectionPos, boolean create) {
        SectionHandle cached = this.sectionCache.get(sectionPos);
        if (cached != null) {
            return cached;
        }

        ChunkAccess chunk = this.getChunkAccess(SectionPos.x(sectionPos), SectionPos.z(sectionPos));
        if (chunk == null) {
            return null;
        }

        CircularChunkLightData data = create
            ? ((AttachmentTarget)chunk).getAttachedOrCreate(Salts_lighting.CIRCULAR_LIGHT_DATA)
            : ((AttachmentTarget)chunk).getAttached(Salts_lighting.CIRCULAR_LIGHT_DATA);
        if (data == null) {
            return null;
        }

        if (!data.isCurrentVersion()) {
            if (!create) {
                return null;
            }

            data.prepareForRebuild();
        }

        int sectionY = SectionPos.y(sectionPos);
        short[] levels = create ? data.getOrCreateSection(sectionY) : data.getSection(sectionY);
        short[] sourceVectors = create ? data.getOrCreateSourceSection(sectionY) : data.getSourceSection(sectionY);
        if (levels == null) {
            return null;
        }

        if (sourceVectors == null) {
            return null;
        }

        SectionHandle handle = new SectionHandle(chunk, data, sectionY, levels, sourceVectors, countNonZero(levels));
        this.sectionCache.put(sectionPos, handle);
        return handle;
    }

    @Nullable
    private ChunkAccess getChunkAccess(int sectionX, int sectionZ) {
        LightChunk lightChunk = this.chunkSource.getChunkForLighting(sectionX, sectionZ);
        return lightChunk instanceof ChunkAccess chunkAccess ? chunkAccess : null;
    }

    private static int indexInSection(long blockPos) {
        return SectionPos.sectionRelative(BlockPos.getX(blockPos))
            | (SectionPos.sectionRelative(BlockPos.getZ(blockPos)) << 4)
            | (SectionPos.sectionRelative(BlockPos.getY(blockPos)) << 8);
    }

    private static int countNonZero(short[] levels) {
        int count = 0;
        for (short level : levels) {
            if (level != 0) {
                count++;
            }
        }

        return count;
    }

    private static final class SectionHandle {
        private final ChunkAccess chunk;
        private final CircularChunkLightData data;
        private final int sectionY;
        private final short[] levels;
        private final short[] sourceVectors;
        private int nonZeroCount;

        private SectionHandle(
            ChunkAccess chunk,
            CircularChunkLightData data,
            int sectionY,
            short[] levels,
            short[] sourceVectors,
            int nonZeroCount
        ) {
            this.chunk = chunk;
            this.data = data;
            this.sectionY = sectionY;
            this.levels = levels;
            this.sourceVectors = sourceVectors;
            this.nonZeroCount = nonZeroCount;
        }
    }
}
