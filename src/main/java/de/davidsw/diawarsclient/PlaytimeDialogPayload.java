package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Server-to-client request to open the playtime stats screen.
 *
 * <p>Wire format: {@code ClientboundCustomPayloadPacket} with id
 * {@code diawars:playtime_dialog} and a single {@code STRING_UTF8} JSON
 * document containing the player's playtime stats.</p>
 */
public record PlaytimeDialogPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<PlaytimeDialogPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "playtime_dialog"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PlaytimeDialogPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    PlaytimeDialogPayload::json,
                    PlaytimeDialogPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
