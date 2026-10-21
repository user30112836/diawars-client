package de.davidsw.diawarsclient;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public class DiawarsClient implements ClientModInitializer {
	public static final String MOD_ID = "diawars-client";

	/**
	 * Set when the server asks us to open the upload UI (via the
	 * {@code diawars:image_open} signal, e.g. from the images menu or
	 * {@code /image upload}). The screen opens on the next client tick
	 * because screen changes must not happen inside network handling.
	 */
	private static volatile boolean pendingOpenUploadScreen;

	/**
	 * JSON of the latest {@code diawars:text_input} dialog request; parsed and
	 * opened on the next client tick, see {@link TextInputScreen}.
	 */
	private static volatile String pendingTextInputJson;

	/**
	 * JSON of the latest {@code diawars:report_dialog} dialog request; parsed
	 * and opened on the next client tick, see {@link ReportDialogScreen}.
	 */
	private static volatile String pendingReportDialogJson;

	/**
	 * JSON of the latest {@code diawars:screenshot} request; handled on the
	 * next client tick because the capture must run on the render thread, see
	 * {@link ReportScreenshot}.
	 */
	private static volatile String pendingScreenshotJson;

	@Override
	public void onInitializeClient() {
		PayloadTypeRegistry.serverboundPlay().register(ClientInfoPayload.TYPE, ClientInfoPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ImagePayload.TYPE, ImagePayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ImageRequestPayload.TYPE, ImageRequestPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ImageOfferPayload.TYPE, ImageOfferPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ImageCheckPayload.TYPE, ImageCheckPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ReportSubmitPayload.TYPE, ReportSubmitPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ImageOpenPayload.TYPE, ImageOpenPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ImageDataPayload.TYPE, ImageDataPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ImageAcceptPayload.TYPE, ImageAcceptPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(TextInputPayload.TYPE, TextInputPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ScreenshotPayload.TYPE, ScreenshotPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ReportDialogPayload.TYPE, ReportDialogPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ImageCheckOkPayload.TYPE, ImageCheckOkPayload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(ImageOpenPayload.TYPE, (payload, context) -> pendingOpenUploadScreen = true);
		ClientPlayNetworking.registerGlobalReceiver(TextInputPayload.TYPE, (payload, context) -> pendingTextInputJson = payload.json());
		ClientPlayNetworking.registerGlobalReceiver(ScreenshotPayload.TYPE, (payload, context) -> pendingScreenshotJson = payload.json());
		ClientPlayNetworking.registerGlobalReceiver(ReportDialogPayload.TYPE, (payload, context) -> pendingReportDialogJson = payload.json());
		ClientPlayNetworking.registerGlobalReceiver(ImageCheckOkPayload.TYPE,
				(payload, context) -> context.client().execute(() -> ImageUploader.handleCheckOk(payload.json())));
		ClientPlayNetworking.registerGlobalReceiver(ImageDataPayload.TYPE,
				(payload, context) -> context.client().execute(() -> ImageDownloader.handleDataJson(context.client(), payload.json())));
		ClientPlayNetworking.registerGlobalReceiver(ImageAcceptPayload.TYPE,
				(payload, context) -> context.client().execute(() -> ImageUploader.handleAccept(payload.json())));

		ImageDownloader.init(json -> ClientPlayNetworking.canSend(ImageRequestPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendRequest(json));
		ImageUploader.initOfferSender(json -> ClientPlayNetworking.canSend(ImageOfferPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendOffer(json));
		ImageUploader.initCheckSender(json -> ClientPlayNetworking.canSend(ImageCheckPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendImageCheck(json));
		// Report screenshots upload without a screen; failures go to chat.
		ImageUploader.initErrorFeedback(message -> Minecraft.getInstance().execute(() ->
				Minecraft.getInstance().showDebugChat(Component.literal(message))));
		// Uploads prepare on the background thread; the offer send hops back
		// to the client thread through this hook.
		ImageUploader.initMainRunner(Minecraft.getInstance()::execute);
		ReportDialogScreen.initSubmitSender(json -> ClientPlayNetworking.canSend(ReportSubmitPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendReportSubmit(json));

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			String json = ClientInfoCollector.collectAsJson();
			sender.sendPacket(new ClientInfoPayload(json));
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			ImageUploader.clearQueue();
			ImageDownloader.clearSession(client);
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (pendingOpenUploadScreen) {
				pendingOpenUploadScreen = false;
				client.setScreenAndShow(new ImageUploadScreen());
			}
			String pendingTextInput = pendingTextInputJson;
			if (pendingTextInput != null) {
				pendingTextInputJson = null;
				TextInputScreen textInputScreen = TextInputScreen.parseOrNull(pendingTextInput);
				if (textInputScreen != null) {
					client.setScreenAndShow(textInputScreen);
				}
			}
			String pendingReportDialog = pendingReportDialogJson;
			if (pendingReportDialog != null) {
				pendingReportDialogJson = null;
				ReportDialogScreen reportDialogScreen = ReportDialogScreen.parseOrNull(pendingReportDialog);
				if (reportDialogScreen != null) {
					client.setScreenAndShow(reportDialogScreen);
				}
			}
			String pendingScreenshot = pendingScreenshotJson;
			if (pendingScreenshot != null) {
				if (client.gui.screen() instanceof ReportDialogScreen) {
					// The dialog that requested the screenshot is still on
					// screen — wait so the capture shows the world, not the
					// submit overlay.
				} else {
					pendingScreenshotJson = null;
					if (client.player != null) {
						ReportScreenshot.handle(client, pendingScreenshot);
					}
				}
			}
			ImageUploader.tickOffer();
			ImageDownloader.tick(client);
			drainUploadQueue(client);
			ImageUploader.tickBatch();
		});

		// Small bottom-right progress overlay while an image upload runs
		// (see ImageUploadOverlay); renders nothing once everything is sent.
		HudElementRegistry.addLast(
				Identifier.fromNamespaceAndPath(MOD_ID, "image_upload_overlay"),
				(extractor, deltaTracker) -> ImageUploadOverlay.extract(extractor));
	}

	private static boolean sendRequest(String json) {
		try {
			ClientPlayNetworking.send(new ImageRequestPayload(json));
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static boolean sendOffer(String json) {
		try {
			ClientPlayNetworking.send(new ImageOfferPayload(json));
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static boolean sendReportSubmit(String json) {
		try {
			ClientPlayNetworking.send(new ReportSubmitPayload(json));
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static boolean sendImageCheck(String json) {
		try {
			ClientPlayNetworking.send(new ImageCheckPayload(json));
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static void drainUploadQueue(Minecraft client) {
		if (client.getConnection() == null || !ImageUploader.hasQueued()) {
			return;
		}
		int sent = 0;
		while (sent < 8 && ImageUploader.hasQueued() && ClientPlayNetworking.canSend(ImagePayload.TYPE)) {
			ClientPlayNetworking.send(new ImagePayload(ImageUploader.poll()));
			sent++;
		}
	}
}
