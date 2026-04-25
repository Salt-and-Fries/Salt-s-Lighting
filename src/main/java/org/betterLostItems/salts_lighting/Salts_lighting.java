package org.betterLostItems.salts_lighting;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import org.betterLostItems.salts_lighting.light.CircularChunkLightData;

public class Salts_lighting implements ModInitializer {
    public static final AttachmentType<CircularChunkLightData> CIRCULAR_LIGHT_DATA = AttachmentRegistry.create(
        Identifier.fromNamespaceAndPath("salts_lighting", "circular_block_light"),
        builder -> {
            builder.persistent(CircularChunkLightData.CODEC);
            builder.initializer(CircularChunkLightData::new);
        }
    );

    @Override
    public void onInitialize() {
    }
}
