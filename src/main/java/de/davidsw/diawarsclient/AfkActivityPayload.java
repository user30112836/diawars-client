package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Serverbound AFK activity report (see {@link AfkActivityTracker}): a JSON
 * document {@code {"inputs": N}} where N is the cumulative number of client
 * ticks on which real local input was seen since joining. The plugin only
 * treats the player as active while this counter keeps advancing, so fake
 * server-visible movement alone no longer resets the AFK timer.
 *
 * <p>Wire format: {@code ServerboundCustomPayloadPacket} with id
 * {@code diawars:afk_activity} and a single {@code STRING_UTF8} body.</p>
 */
public record AfkActivityPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<AfkActivityPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "afk_activity"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AfkActivityPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    AfkActivityPayload::json,
                    AfkActivityPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
