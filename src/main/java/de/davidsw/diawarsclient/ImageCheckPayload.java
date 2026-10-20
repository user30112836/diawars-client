package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Client-to-server pre-check of split upload names (see {@link ImageUploader}
 * batch mode): {@code {"names": ["bd12(1)", "bd12(2)" ...]}}. The server
 * answers on {@code diawars:image_check_ok}, see
 * {@link ImageCheckOkPayload}; the whole split upload is cancelled when any
 * name is taken, invalid or the image limit has no headroom.
 */
public record ImageCheckPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ImageCheckPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "image_check"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ImageCheckPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    ImageCheckPayload::json,
                    ImageCheckPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
