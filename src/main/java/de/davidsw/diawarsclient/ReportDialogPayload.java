package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Server-to-client request to open the report dialog (see {@link ReportDialogScreen}).
 *
 * <p>Wire format: {@code ClientboundCustomPayloadPacket} with id
 * {@code diawars:report_dialog} and a single {@code STRING_UTF8} JSON document:
 * {@code {"handImage": true, "reasonMax": 240}}. {@code handImage} tells the
 * dialog whether the server saw a Diawars image map in the main hand at open
 * time (pre-checks the hand-image checkbox); {@code reasonMax} bounds the
 * reason text server-side. The submit flows back through
 * {@code diawars:report_submit}, see {@link ReportSubmitPayload}.</p>
 */
public record ReportDialogPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ReportDialogPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "report_dialog"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ReportDialogPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    ReportDialogPayload::json,
                    ReportDialogPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
