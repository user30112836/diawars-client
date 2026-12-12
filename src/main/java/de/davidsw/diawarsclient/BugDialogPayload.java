package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Server-to-client request to open the bug dialog (see {@link BugDialogScreen}).
 *
 * <p>Wire format: {@code ClientboundCustomPayloadPacket} with id
 * {@code diawars:bug_dialog} and a single {@code STRING_UTF8} JSON document:
 * {@code {"descriptionMax": 240}}. The submit flows back through
 * {@code diawars:bug_submit}, see {@link BugSubmitPayload}.</p>
 */
public record BugDialogPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<BugDialogPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "bug_dialog"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BugDialogPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    BugDialogPayload::json,
                    BugDialogPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
