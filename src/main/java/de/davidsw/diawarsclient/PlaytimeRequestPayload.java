package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Client-to-server request to refresh the playtime stats screen.
 */
public record PlaytimeRequestPayload() implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<PlaytimeRequestPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "playtime_request"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PlaytimeRequestPayload> CODEC =
            StreamCodec.unit(new PlaytimeRequestPayload());

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
