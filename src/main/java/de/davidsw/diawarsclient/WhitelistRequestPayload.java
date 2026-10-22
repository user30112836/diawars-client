package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Client-to-server submit of a "please add this mod to the whitelist"
 * request from the whitelist dialog (see {@link WhitelistScreen}).
 *
 * <p>Wire format: {@code ServerboundCustomPayloadPacket} with id
 * {@code diawars:whitelist_request} and a single {@code STRING_UTF8} JSON
 * document: {@code {"name": "Display Name"}}. Only the display name is
 * sent; the server validates it against the whitelist and open requests,
 * stores the request and answers in chat.</p>
 */
public record WhitelistRequestPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<WhitelistRequestPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "whitelist_request"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WhitelistRequestPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    WhitelistRequestPayload::json,
                    WhitelistRequestPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
