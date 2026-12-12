package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Client-to-server submit of the completed bug dialog (see
 * {@link BugDialogScreen}).
 *
 * <p>Wire format: {@code ServerboundCustomPayloadPacket} with id
 * {@code diawars:bug_submit} and a single {@code STRING_UTF8} JSON document:
 * {@code {"description": "...", "shot": true}}. The server answers in chat
 * and — when {@code shot} was chosen — requests the screenshot capture through
 * {@code diawars:screenshot} right away.</p>
 */
public record BugSubmitPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<BugSubmitPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "bug_submit"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BugSubmitPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    BugSubmitPayload::json,
                    BugSubmitPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
