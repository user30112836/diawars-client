package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Server-to-client request to open a text input dialog (see {@link TextInputScreen}).
 *
 * <p>Wire format: {@code ClientboundCustomPayloadPacket} with id
 * {@code diawars:text_input} and a single {@code STRING_UTF8} JSON document:
 * {@code {"command": "bug report ", "title": "...", "label": "...",
 * "hint": "...", "maxLength": 244}}. The server sends it when the player
 * clicks a menu entry that needs typed input, e.g. bug reports or event
 * names. On submit the screen runs the command prefix plus the typed text
 * through {@code ClientPacketListener#sendCommand}, exactly like typing it in
 * chat; the server never sees a separate answer payload.</p>
 */
public record TextInputPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<TextInputPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "text_input"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TextInputPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    TextInputPayload::json,
                    TextInputPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
