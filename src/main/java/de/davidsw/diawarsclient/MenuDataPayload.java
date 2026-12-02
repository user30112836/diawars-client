package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/** Server-to-client menu GUI section data. */
public record MenuDataPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MenuDataPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "menu_data"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MenuDataPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, MenuDataPayload::json, MenuDataPayload::new);

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
