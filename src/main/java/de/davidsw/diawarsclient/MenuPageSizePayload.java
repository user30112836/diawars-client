package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/** Client-to-server handshake: {"rows": N} gallery rows that fit on screen. */
public record MenuPageSizePayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MenuPageSizePayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "menu_page_size"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MenuPageSizePayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, MenuPageSizePayload::json, MenuPageSizePayload::new);

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
