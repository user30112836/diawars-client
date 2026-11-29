package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/** Server-to-client signal to open the player menu GUI. */
public record MenuOpenPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MenuOpenPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "menu_open"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MenuOpenPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, MenuOpenPayload::json, MenuOpenPayload::new);

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
