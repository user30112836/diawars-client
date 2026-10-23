package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Server-to-client request to open the mod whitelist dialog (see
 * {@link WhitelistScreen}).
 *
 * <p>Wire format: {@code ClientboundCustomPayloadPacket} with id
 * {@code diawars:whitelist_dialog} and a single {@code STRING_UTF8} JSON
 * document: {@code {"mods": ["AppleSkin", ...], "installed": ["Sodium", ...],
 * "requestMax": 40}}. {@code mods} lists the allowed mods by display name
 * (server-sorted); {@code installed} lists the display names the player
 * already has loaded (drawn yellow, see {@link WhitelistScreen});
 * {@code requestMax} bounds the optional request field server-side. Submit
 * flows back through {@code diawars:whitelist_request}, see
 * {@link WhitelistRequestPayload}.</p>
 */
public record WhitelistDialogPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<WhitelistDialogPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "whitelist_dialog"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WhitelistDialogPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    WhitelistDialogPayload::json,
                    WhitelistDialogPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
