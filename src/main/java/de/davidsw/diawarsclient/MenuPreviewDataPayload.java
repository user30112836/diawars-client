package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/** Server-to-client base64 thumbnail answer for the gallery menu. */
public record MenuPreviewDataPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MenuPreviewDataPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "menu_preview_data"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MenuPreviewDataPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, MenuPreviewDataPayload::json, MenuPreviewDataPayload::new);

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
