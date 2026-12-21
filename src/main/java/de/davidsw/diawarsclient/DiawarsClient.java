package de.davidsw.diawarsclient;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public class DiawarsClient implements ClientModInitializer {
	public static final String MOD_ID = "diawars-client";
	private static final Gson GSON = new Gson();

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
	 * JSON of the latest {@code diawars:bug_dialog} dialog request; parsed
	 * and opened on the next client tick, see {@link BugDialogScreen}.
	 */
	private static volatile String pendingBugDialogJson;

	/**
	 * JSON of the latest {@code diawars:whitelist_dialog} dialog request;
	 * parsed and opened on the next client tick, see {@link WhitelistScreen}.
	 */
	private static volatile String pendingWhitelistDialogJson;

	/**
	 * JSON of the latest {@code diawars:playtime_dialog} dialog request;
	 * parsed and opened on the next client tick, see {@link PlaytimeScreen}.
	 */
	private static volatile String pendingPlaytimeDialogJson;
	private static int playtimeRefreshIn;

	/**
	 * JSON of the latest {@code diawars:screenshot} request; handled on the
	 * next client tick because the capture must run on the render thread, see
	 * {@link ReportScreenshot}.
	 */
	private static volatile String pendingScreenshotJson;

	/** JSON of the latest {@code diawars:menu_open} request. */
	private static volatile String pendingMenuOpenJson;

	@Override
	public void onInitializeClient() {
		// Menu opener key: a real vanilla KeyMapping, so it appears in the
		// Minecraft control settings and persists in options.txt. Must be
		// registered before Options is created (KeyMappingHelper throws after).
		KeyMappingHelper.registerKeyMapping(MenuKeyBinding.create(MOD_ID));
		// Trigger/Toggles shortcuts: same category, unbound by default.
		for (net.minecraft.client.KeyMapping toggleKey : ToggleKeyBindings.create(MOD_ID, MenuKeyBinding.category())) {
			KeyMappingHelper.registerKeyMapping(toggleKey);
		}
		PayloadTypeRegistry.serverboundPlay().register(ClientInfoPayload.TYPE, ClientInfoPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(AfkActivityPayload.TYPE, AfkActivityPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(HandshakePayload.TYPE, HandshakePayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ImagePayload.TYPE, ImagePayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ImageRequestPayload.TYPE, ImageRequestPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ImageOfferPayload.TYPE, ImageOfferPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ImageCheckPayload.TYPE, ImageCheckPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ReportSubmitPayload.TYPE, ReportSubmitPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(BugSubmitPayload.TYPE, BugSubmitPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(WhitelistRequestPayload.TYPE, WhitelistRequestPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(PlaytimeRequestPayload.TYPE, PlaytimeRequestPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(MenuFetchPayload.TYPE, MenuFetchPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(MenuActionPayload.TYPE, MenuActionPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(MenuPreviewRequestPayload.TYPE, MenuPreviewRequestPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(MenuPageSizePayload.TYPE, MenuPageSizePayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ImageOpenPayload.TYPE, ImageOpenPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(HandshakeAckPayload.TYPE, HandshakeAckPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ImageDataPayload.TYPE, ImageDataPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ImageAcceptPayload.TYPE, ImageAcceptPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(TextInputPayload.TYPE, TextInputPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ScreenshotPayload.TYPE, ScreenshotPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ReportDialogPayload.TYPE, ReportDialogPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(BugDialogPayload.TYPE, BugDialogPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(WhitelistDialogPayload.TYPE, WhitelistDialogPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(PlaytimeDialogPayload.TYPE, PlaytimeDialogPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ImageCheckOkPayload.TYPE, ImageCheckOkPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MenuOpenPayload.TYPE, MenuOpenPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MenuDataPayload.TYPE, MenuDataPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MenuPreviewDataPayload.TYPE, MenuPreviewDataPayload.CODEC);
		// Handshake acks confirm the plugin; everything else stays gated and is
		// dropped while the handshake has not confirmed the plugin (or timed out).
		ClientPlayNetworking.registerGlobalReceiver(HandshakeAckPayload.TYPE,
				(payload, context) -> context.client().execute(ServerHandshake::onAck));
		ClientPlayNetworking.registerGlobalReceiver(ImageOpenPayload.TYPE,
				(payload, context) -> {
					if (ServerHandshake.isActive()) {
						pendingOpenUploadScreen = true;
					}
				});
		ClientPlayNetworking.registerGlobalReceiver(TextInputPayload.TYPE,
				(payload, context) -> {
					if (ServerHandshake.isActive()) {
						pendingTextInputJson = payload.json();
					}
				});
		ClientPlayNetworking.registerGlobalReceiver(ScreenshotPayload.TYPE,
				(payload, context) -> {
					if (ServerHandshake.isActive()) {
						pendingScreenshotJson = payload.json();
					}
				});
		ClientPlayNetworking.registerGlobalReceiver(ReportDialogPayload.TYPE,
				(payload, context) -> {
					if (ServerHandshake.isActive()) {
						pendingReportDialogJson = payload.json();
					}
				});
		ClientPlayNetworking.registerGlobalReceiver(BugDialogPayload.TYPE,
				(payload, context) -> {
					if (ServerHandshake.isActive()) {
						pendingBugDialogJson = payload.json();
					}
				});
		ClientPlayNetworking.registerGlobalReceiver(WhitelistDialogPayload.TYPE,
				(payload, context) -> {
					if (ServerHandshake.isActive()) {
						pendingWhitelistDialogJson = payload.json();
					}
				});
		ClientPlayNetworking.registerGlobalReceiver(PlaytimeDialogPayload.TYPE,
				(payload, context) -> {
					if (ServerHandshake.isActive()) {
						pendingPlaytimeDialogJson = payload.json();
					}
				});
		ClientPlayNetworking.registerGlobalReceiver(ImageCheckOkPayload.TYPE,
				(payload, context) -> context.client().execute(() -> {
					if (ServerHandshake.isActive()) {
						ImageUploader.handleCheckOk(payload.json());
					}
				}));
		ClientPlayNetworking.registerGlobalReceiver(MenuOpenPayload.TYPE,
				(payload, context) -> {
					if (ServerHandshake.isActive()) {
						pendingMenuOpenJson = payload.json();
					}
				});
		ClientPlayNetworking.registerGlobalReceiver(MenuDataPayload.TYPE,
				(payload, context) -> context.client().execute(() -> {
					if (ServerHandshake.isActive()) {
						handleMenuData(payload.json());
					}
				}));
		ClientPlayNetworking.registerGlobalReceiver(MenuPreviewDataPayload.TYPE,
				(payload, context) -> context.client().execute(() -> {
					if (ServerHandshake.isActive()) {
						MenuPreviewCache.handleData(context.client(), payload.json());
					}
				}));
		ClientPlayNetworking.registerGlobalReceiver(ImageDataPayload.TYPE,
				(payload, context) -> context.client().execute(() -> {
					if (ServerHandshake.isActive()) {
						ImageDownloader.handleDataJson(context.client(), payload.json());
					}
				}));
		ClientPlayNetworking.registerGlobalReceiver(ImageAcceptPayload.TYPE,
				(payload, context) -> context.client().execute(() -> {
					if (ServerHandshake.isActive()) {
						ImageUploader.handleAccept(payload.json());
					}
				}));

		// The handshake decides whether this server has the Diawars plugin —
		// every send path below checks ServerHandshake.isActive() first.
		ServerHandshake.init(
				() -> {
					if (Minecraft.getInstance().getConnection() == null) {
						return false;
					}
					try {
						ClientPlayNetworking.send(new HandshakePayload());
						return true;
					} catch (Exception e) {
						return false;
					}
				},
				() -> {
					// First confirmed probe per connection: announce the client.
					// False while not fully in-world: ServerHandshake retries
					// in tick() instead of dropping the announcement.
					Minecraft minecraft = Minecraft.getInstance();
					if (minecraft.getConnection() == null || minecraft.player == null) {
						return false;
					}
					try {
						ClientPlayNetworking.send(new ClientInfoPayload(ClientInfoCollector.collectAsJson()));
						return true;
					} catch (Exception e) {
						return false;
					}
				});
		ImageDownloader.init(json -> ServerHandshake.isActive()
				&& ClientPlayNetworking.canSend(ImageRequestPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendRequest(json));
		ImageUploader.initOfferSender(json -> ServerHandshake.isActive()
				&& ClientPlayNetworking.canSend(ImageOfferPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendOffer(json));
		ImageUploader.initCheckSender(json -> ServerHandshake.isActive()
				&& ClientPlayNetworking.canSend(ImageCheckPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendImageCheck(json));
		// Report screenshots upload without a screen; failures go to chat.
		ImageUploader.initErrorFeedback(message -> Minecraft.getInstance().execute(() ->
				{
                    if (Minecraft.getInstance().player != null) {
                        Minecraft.getInstance().player.sendSystemMessage(Component.literal(message));
                    } else {
                        Minecraft.getInstance().showDebugChat(Component.literal(message));
                    }
                }));
		// Uploads prepare on the background thread; the offer send hops back
		// to the client thread through this hook.
		ImageUploader.initMainRunner(Minecraft.getInstance()::execute);
		ReportDialogScreen.initSubmitSender(json -> ServerHandshake.isActive()
				&& ClientPlayNetworking.canSend(ReportSubmitPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendReportSubmit(json));
		BugDialogScreen.initSubmitSender(json -> ServerHandshake.isActive()
				&& ClientPlayNetworking.canSend(BugSubmitPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendBugSubmit(json));
		WhitelistScreen.initRequestSender(json -> ServerHandshake.isActive()
				&& ClientPlayNetworking.canSend(WhitelistRequestPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendWhitelistRequest(json));
		MenuCache.init(
				json -> ServerHandshake.isActive()
						&& ClientPlayNetworking.canSend(MenuFetchPayload.TYPE)
						&& Minecraft.getInstance().getConnection() != null
						&& sendMenuFetch(json),
				json -> ServerHandshake.isActive()
						&& ClientPlayNetworking.canSend(MenuActionPayload.TYPE)
						&& Minecraft.getInstance().getConnection() != null
						&& sendMenuAction(json),
				json -> ServerHandshake.isActive()
						&& ClientPlayNetworking.canSend(MenuPageSizePayload.TYPE)
						&& Minecraft.getInstance().getConnection() != null
						&& sendMenuPageSize(json));
		MenuPreviewCache.init(json -> ServerHandshake.isActive()
				&& ClientPlayNetworking.canSend(MenuPreviewRequestPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendMenuPreview(json));
		AfkActivityTracker.init(json -> ServerHandshake.isActive()
				&& ClientPlayNetworking.canSend(AfkActivityPayload.TYPE)
				&& Minecraft.getInstance().getConnection() != null
				&& sendAfkActivity(json));

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			// Only the state; the probe itself is sent by ServerHandshake.tick()
			// on the first world sighting, after Fabric has queued the client's
			// channel registration packet (JOIN fires before it, and a probe
			// answered before the registration is dropped: the plugin only
			// sends the ack to channels it has seen). client_info follows
			// after the ack.
			ServerHandshake.onJoined();
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			ServerHandshake.onDisconnected();
			ImageUploader.clearQueue();
			ImageDownloader.clearSession(client);
			MenuCache.clear();
			AfkActivityTracker.reset();
			MenuStartLocation.clear();
			MenuPreviewCache.clear(client);
			PlayerHeadCache.clear();
			MenuViewerIcons.clear();
			pendingMenuOpenJson = null;
			// Nothing queued for the old server may fire on the next one.
			pendingScreenshotJson = null;
			pendingTextInputJson = null;
			pendingReportDialogJson = null;
			pendingBugDialogJson = null;
			pendingWhitelistDialogJson = null;
			pendingPlaytimeDialogJson = null;
			pendingOpenUploadScreen = false;
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			ServerHandshake.tick(client);
			MenuKeyBinding.tick(client);
			ToggleKeyBindings.tick(client);
			AfkActivityTracker.tick(client);
			if (pendingOpenUploadScreen) {
				pendingOpenUploadScreen = false;
				ImageUploadScreen uploadScreen = new ImageUploadScreen();
				if (client.gui.screen() instanceof MenuBaseScreen menu) uploadScreen.setParent(menu);
				client.gui.setScreen(uploadScreen);
			}
			String pendingTextInput = pendingTextInputJson;
			if (pendingTextInput != null) {
				pendingTextInputJson = null;
				TextInputScreen textInputScreen = TextInputScreen.parseOrNull(pendingTextInput);
				if (textInputScreen != null && client.player != null) {
					if (client.gui.screen() instanceof MenuBaseScreen menu) textInputScreen.setParent(menu);
					client.gui.setScreen(textInputScreen);
				}
			}
			String pendingReportDialog = pendingReportDialogJson;
			if (pendingReportDialog != null) {
				pendingReportDialogJson = null;
				ReportDialogScreen reportDialogScreen = ReportDialogScreen.parseOrNull(pendingReportDialog);
				if (reportDialogScreen != null && client.player != null) {
					if (client.gui.screen() instanceof MenuBaseScreen menu) reportDialogScreen.setParent(menu);
					client.gui.setScreen(reportDialogScreen);
				}
			}
			String pendingBugDialog = pendingBugDialogJson;
			if (pendingBugDialog != null) {
				pendingBugDialogJson = null;
				BugDialogScreen bugDialogScreen = BugDialogScreen.parseOrNull(pendingBugDialog);
				if (bugDialogScreen != null && client.player != null) {
					if (client.gui.screen() instanceof MenuBaseScreen menu) bugDialogScreen.setParent(menu);
					client.gui.setScreen(bugDialogScreen);
				}
			}
			String pendingWhitelistDialog = pendingWhitelistDialogJson;
			if (pendingWhitelistDialog != null) {
				pendingWhitelistDialogJson = null;
				WhitelistScreen whitelistScreen = WhitelistScreen.parseOrNull(pendingWhitelistDialog);
				if (whitelistScreen != null && client.player != null) {
					if (client.gui.screen() instanceof MenuBaseScreen menu) whitelistScreen.setParent(menu);
					client.gui.setScreen(whitelistScreen);
				}
			}
			String pendingPlaytimeDialog = pendingPlaytimeDialogJson;
			if (pendingPlaytimeDialog != null) {
				pendingPlaytimeDialogJson = null;
				if (client.gui.screen() instanceof PlaytimeScreen playtimeScreen) {
					playtimeScreen.update(pendingPlaytimeDialog);
				} else {
					PlaytimeScreen playtimeScreen = PlaytimeScreen.parseOrNull(pendingPlaytimeDialog);
					if (playtimeScreen != null && client.player != null) {
						if (client.gui.screen() instanceof MenuBaseScreen menu) playtimeScreen.setParent(menu);
						client.gui.setScreen(playtimeScreen);
					}
				}
			}
			if (client.gui.screen() instanceof PlaytimeScreen) {
				if (ServerHandshake.isActive()) {
					playtimeRefreshIn--;
					if (playtimeRefreshIn <= 0) {
						try {
							ClientPlayNetworking.send(new PlaytimeRequestPayload());
						} catch (Exception ignored) {
						}
						playtimeRefreshIn = 20;
					}
				}
			} else {
				playtimeRefreshIn = 0;
			}
			String pendingScreenshot = pendingScreenshotJson;
			if (pendingScreenshot != null) {
				if (client.gui.screen() instanceof ReportDialogScreen
						|| client.gui.screen() instanceof BugDialogScreen) {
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
			String pendingMenuOpen = pendingMenuOpenJson;
			if (pendingMenuOpen != null) {
				pendingMenuOpenJson = null;
				MenuScreens.open(client, pendingMenuOpen);
			}
			ImageUploader.tickOffer();
			ImageDownloader.tick(client);
			drainUploadQueue(client);
			ImageUploader.tickBatch();
		});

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

	private static boolean sendBugSubmit(String json) {
		try {
			ClientPlayNetworking.send(new BugSubmitPayload(json));
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static boolean sendWhitelistRequest(String json) {
		try {
			ClientPlayNetworking.send(new WhitelistRequestPayload(json));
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
		if (!ServerHandshake.isActive()
				|| client.getConnection() == null
				|| !ImageUploader.hasQueued()) {
			return;
		}
		int sent = 0;
		while (sent < 8 && ImageUploader.hasQueued() && ClientPlayNetworking.canSend(ImagePayload.TYPE)) {
			ClientPlayNetworking.send(new ImagePayload(ImageUploader.poll()));
			sent++;
		}
	}

	private static boolean sendAfkActivity(String json) {
		try {
			ClientPlayNetworking.send(new AfkActivityPayload(json));
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static boolean sendMenuFetch(String json) {
		try {
			ClientPlayNetworking.send(new MenuFetchPayload(json));
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static boolean sendMenuAction(String json) {
		try {
			ClientPlayNetworking.send(new MenuActionPayload(json));
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static boolean sendMenuPreview(String json) {
		try {
			ClientPlayNetworking.send(new MenuPreviewRequestPayload(json));
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static boolean sendMenuPageSize(String json) {
		try {
			ClientPlayNetworking.send(new MenuPageSizePayload(json));
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static void handleMenuData(String json) {
		try {
			JsonObject doc = GSON.fromJson(json, JsonObject.class);
			if (doc == null) return;
			String section = doc.has("section") && doc.get("section").isJsonPrimitive() ? doc.get("section").getAsString() : "";
			String filter = doc.has("filter") && doc.get("filter").isJsonPrimitive() ? doc.get("filter").getAsString() : "";
			JsonObject data = doc.has("data") && doc.get("data").isJsonObject() ? doc.getAsJsonObject("data") : new JsonObject();
			if (!section.isEmpty()) {
				MenuCache.put(section, filter, data);
			}
		} catch (Exception ignored) {
		}
	}
}
