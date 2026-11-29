package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/** Client-to-server menu GUI action. */
public record MenuActionPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MenuActionPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "menu_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MenuActionPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, MenuActionPayload::json, MenuActionPayload::new);

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
