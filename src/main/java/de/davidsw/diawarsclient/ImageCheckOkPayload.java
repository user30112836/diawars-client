package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Server-to-client answer of a split upload name pre-check (see
 * {@link ImageCheckPayload}): {@code {"ok": true}} or
 * {@code {"ok": false, "error": "<red>...</red>"}}. On ok=false the whole
 * split upload is cancelled and the error shows in the upload dialog
 * (MiniMessage tags stripped, like accept errors).
 */
public record ImageCheckOkPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ImageCheckOkPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "image_check_ok"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ImageCheckOkPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    ImageCheckOkPayload::json,
                    ImageCheckOkPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
