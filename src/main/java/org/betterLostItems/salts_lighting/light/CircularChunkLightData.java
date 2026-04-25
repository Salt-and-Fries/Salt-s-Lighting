package org.betterLostItems.salts_lighting.light;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CircularChunkLightData {
    public static final int CACHE_VERSION = 2;

    private static final Codec<Map<String, List<Integer>>> SECTION_CODEC = Codec.unboundedMap(Codec.STRING, Codec.INT.listOf());

    public static final Codec<CircularChunkLightData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.INT.optionalFieldOf("version", CACHE_VERSION).forGetter(CircularChunkLightData::version),
        Codec.BOOL.optionalFieldOf("built", false).forGetter(CircularChunkLightData::built),
        SECTION_CODEC.optionalFieldOf("sections", Map.of()).forGetter(CircularChunkLightData::serializeSections),
        SECTION_CODEC.optionalFieldOf("sources", Map.of()).forGetter(CircularChunkLightData::serializeSourceSections)
    ).apply(instance, CircularChunkLightData::deserialize));

    private int version = CACHE_VERSION;
    private boolean built;
    private final Int2ObjectOpenHashMap<SectionData> sections = new Int2ObjectOpenHashMap<>();

    public CircularChunkLightData() {
    }

    private static CircularChunkLightData deserialize(
        int version,
        boolean built,
        Map<String, List<Integer>> serializedSections,
        Map<String, List<Integer>> serializedSourceSections
    ) {
        CircularChunkLightData data = new CircularChunkLightData();
        data.version = version;
        data.built = built;

        for (Map.Entry<String, List<Integer>> entry : serializedSections.entrySet()) {
            int sectionY;
            try {
                sectionY = Integer.parseInt(entry.getKey());
            } catch (NumberFormatException ignored) {
                continue;
            }

            short[] levels = new short[4096];
            for (int packedEntry : entry.getValue()) {
                int localIndex = packedEntry >>> 16;
                int preciseLevel = packedEntry & 0xFFFF;
                if (localIndex >= 0 && localIndex < levels.length && preciseLevel > 0) {
                    levels[localIndex] = (short)preciseLevel;
                }
            }

            short[] sourceVectors = new short[4096];
            fillArray(sourceVectors, (short)CircularSourceVector.INVALID);
            List<Integer> packedSources = serializedSourceSections.get(entry.getKey());
            if (packedSources != null) {
                for (int packedEntry : packedSources) {
                    int localIndex = packedEntry >>> 16;
                    int sourceVector = packedEntry & 0xFFFF;
                    if (localIndex >= 0 && localIndex < sourceVectors.length) {
                        sourceVectors[localIndex] = (short)sourceVector;
                    }
                }
            }

            data.sections.put(sectionY, new SectionData(levels, sourceVectors));
        }

        return data;
    }

    public int version() {
        return this.version;
    }

    public boolean built() {
        return this.built;
    }

    public boolean hasValidCache() {
        return this.built && this.version == CACHE_VERSION;
    }

    public void prepareForRebuild() {
        this.version = CACHE_VERSION;
        this.built = false;
        this.sections.clear();
    }

    public void markBuilt() {
        this.version = CACHE_VERSION;
        this.built = true;
    }

    public boolean isCurrentVersion() {
        return this.version == CACHE_VERSION;
    }

    public short[] getSection(int sectionY) {
        SectionData sectionData = this.sections.get(sectionY);
        return sectionData == null ? null : sectionData.levels();
    }

    public short[] getSourceSection(int sectionY) {
        SectionData sectionData = this.sections.get(sectionY);
        return sectionData == null ? null : sectionData.sourceVectors();
    }

    public short[] getOrCreateSection(int sectionY) {
        return this.getOrCreateSectionData(sectionY).levels();
    }

    public short[] getOrCreateSourceSection(int sectionY) {
        return this.getOrCreateSectionData(sectionY).sourceVectors();
    }

    public void removeSection(int sectionY) {
        this.sections.remove(sectionY);
    }

    public Iterable<Int2ObjectMap.Entry<SectionData>> sectionEntries() {
        return this.sections.int2ObjectEntrySet();
    }

    private Map<String, List<Integer>> serializeSections() {
        LinkedHashMap<String, List<Integer>> serialized = new LinkedHashMap<>();

        for (Int2ObjectMap.Entry<SectionData> entry : this.sections.int2ObjectEntrySet()) {
            short[] levels = entry.getValue().levels();
            ArrayList<Integer> packedEntries = new ArrayList<>();

            for (int localIndex = 0; localIndex < levels.length; localIndex++) {
                int preciseLevel = Short.toUnsignedInt(levels[localIndex]);
                if (preciseLevel > 0) {
                    packedEntries.add((localIndex << 16) | preciseLevel);
                }
            }

            if (!packedEntries.isEmpty()) {
                serialized.put(Integer.toString(entry.getIntKey()), packedEntries);
            }
        }

        return serialized;
    }

    private Map<String, List<Integer>> serializeSourceSections() {
        LinkedHashMap<String, List<Integer>> serialized = new LinkedHashMap<>();

        for (Int2ObjectMap.Entry<SectionData> entry : this.sections.int2ObjectEntrySet()) {
            short[] levels = entry.getValue().levels();
            short[] sourceVectors = entry.getValue().sourceVectors();
            ArrayList<Integer> packedEntries = new ArrayList<>();

            for (int localIndex = 0; localIndex < sourceVectors.length; localIndex++) {
                if (Short.toUnsignedInt(levels[localIndex]) <= 0) {
                    continue;
                }

                packedEntries.add((localIndex << 16) | Short.toUnsignedInt(sourceVectors[localIndex]));
            }

            if (!packedEntries.isEmpty()) {
                serialized.put(Integer.toString(entry.getIntKey()), packedEntries);
            }
        }

        return serialized;
    }

    private SectionData getOrCreateSectionData(int sectionY) {
        SectionData sectionData = this.sections.get(sectionY);
        if (sectionData == null) {
            short[] levels = new short[4096];
            short[] sourceVectors = new short[4096];
            fillArray(sourceVectors, (short)CircularSourceVector.INVALID);
            sectionData = new SectionData(levels, sourceVectors);
            this.sections.put(sectionY, sectionData);
        }

        return sectionData;
    }

    private static void fillArray(short[] values, short fillValue) {
        for (int i = 0; i < values.length; i++) {
            values[i] = fillValue;
        }
    }

    public record SectionData(short[] levels, short[] sourceVectors) {
    }
}
