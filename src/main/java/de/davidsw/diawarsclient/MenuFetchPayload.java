package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/** Client-to-server request for a menu GUI section. */
public record MenuFetchPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MenuFetchPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "menu_fetch"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MenuFetchPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, MenuFetchPayload::json, MenuFetchPayload::new);

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
