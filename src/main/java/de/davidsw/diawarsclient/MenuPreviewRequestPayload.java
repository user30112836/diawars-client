package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/** Client-to-server request for one gallery image thumbnail. */
public record MenuPreviewRequestPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MenuPreviewRequestPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "menu_preview_req"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MenuPreviewRequestPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, MenuPreviewRequestPayload::json, MenuPreviewRequestPayload::new);

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
