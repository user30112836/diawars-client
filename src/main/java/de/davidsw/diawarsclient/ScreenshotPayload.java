package de.davidsw.diawarsclient;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.NonNull;

/**
 * Server-to-client request to capture a screenshot and upload it as a report
 * attachment (see {@link ReportScreenshot}).
 *
 * <p>Wire format: {@code ClientboundCustomPayloadPacket} with id
 * {@code diawars:screenshot} and a single {@code STRING_UTF8} JSON document:
 * {@code {"report": "17", "file": "report-17"}}. The server sends it when the
 * reporter opts in via {@code /report shot}; the mod captures the current
 * frame and uploads it through the regular offer/chunk pipeline tagged with
 * the report id, so the server stores it under the report instead of the
 * uploader's gallery.</p>
 */
public record ScreenshotPayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ScreenshotPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("diawars", "screenshot"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ScreenshotPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    ScreenshotPayload::json,
                    ScreenshotPayload::new
            );

    @Override
    public @NonNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
