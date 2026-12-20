package de.davidsw.diawarsclient;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side AFK detection: watches the player's real local input and
 * reports it to the plugin, which only keeps a player non-AFK while these
 * reports keep arriving.
 *
 * <p>The server used to infer activity from packets it can see (look
 * changes, swings, sprint toggles, interacts...), which any bot or hacked
 * client can fabricate without a human touching anything, and which misses
 * genuine input that produces no server-visible event (typing in a text
 * field, moving the cursor in a menu). This tracker instead polls the
 * actual input devices every client tick:</p>
 *
 * <ul>
 *   <li>any physical keyboard key currently down (GLFW state, so typing in
 *       chat/menus counts too, not just bound game keys),</li>
 *   <li>any mouse button currently down,</li>
 *   <li>camera look changes of the local player,</li>
 *   <li>cursor movement while a screen is open (in game the cursor is
 *       grabbed and the look change above covers mouse movement),</li>
 *   <li>hotbar slot changes (mouse wheel),</li>
 *   <li>the local player's movement input flags (also covers input sources
 *       GLFW cannot see, e.g. controller mods feeding the vanilla input).</li>
 * </ul>
 *
 * <p>Nothing is sent per input event: once per second the tracker sends one
 * {@code diawars:afk_activity} report with the cumulative count of input
 * ticks, and only if input was seen since the last report. No input, no
 * packet — the server marks the player AFK once the reports stop for the
 * configured threshold. Reports are gated on the handshake like every other
 * send path, and ignored while the window is unfocused (keys pressed in
 * another application are not game input).</p>
 */
public final class AfkActivityTracker {
    /** Report cadence: one packet per second at most, and only after input. */
    private static final int SEND_INTERVAL_TICKS = 20;

    /** Physical keys polled via GLFW (named constants only, all valid codes). */
    private static final int[] KEYS = buildKeys();

    /** Sender provided by the loader (reports {@link AfkActivityPayload}). */
    public interface Sender {
        boolean send(String json);
    }

    private static Sender sender;
    private static boolean baselinesReady;
    private static float lastYaw;
    private static float lastPitch;
    private static double lastMouseX;
    private static double lastMouseY;
    private static int lastSlot = -1;
    /** Cumulative ticks with detected input since the (re)join. */
    private static long inputTicks;
    /** {@link #inputTicks} value of the last successfully sent report. */
    private static long sentInputTicks;
    private static int ticksSinceSend;
    private static int detectCalls;

    private AfkActivityTracker() {
    }

    public static void init(Sender sender) {
        AfkActivityTracker.sender = sender;
    }

    /** Forget all baselines and counters (disconnect): nothing carries over. */
    public static void reset() {
        baselinesReady = false;
        lastSlot = -1;
        inputTicks = 0;
        sentInputTicks = 0;
        ticksSinceSend = 0;
    }

    /**
     * Per-tick duty, call on the client thread every tick: refresh the input
     * baselines, count input ticks and send the throttled report.
     */
    public static void tick(Minecraft client) {
        if (client == null || client.player == null || client.level == null
                || client.getConnection() == null) {
            baselinesReady = false;
            return;
        }
        boolean input = detect(client);
        if (sender == null || !ServerHandshake.isActive() || !client.isWindowActive()) {
            ticksSinceSend = 0;
            return;
        }
        if (input) {
            inputTicks++;
        }
        if (++ticksSinceSend >= SEND_INTERVAL_TICKS) {
            ticksSinceSend = 0;
            if (inputTicks > sentInputTicks
                    && sender.send("{\"inputs\":" + inputTicks + "}")) {
                sentInputTicks = inputTicks;
            }
        }
    }

    /**
     * Samples every input source once and reports whether anything happened
     * since the previous tick. Baselines refresh on every call, so input
     * seen while gated off (handshake pending, window unfocused) does not
     * count as a jump when the gate lifts.
     */
    private static boolean detect(Minecraft client) {
        LocalPlayer player = client.player;
        float yaw = player.getYRot(1f);
        float pitch = player.getXRot(1f);
        double mouseX = client.mouseHandler.xpos();
        double mouseY = client.mouseHandler.ypos();
        int slot = player.getInventory().getSelectedSlot();
        if (!baselinesReady) {
            lastYaw = yaw;
            lastPitch = pitch;
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            lastSlot = slot;
            baselinesReady = true;
            return false;
        }
        boolean input = yaw != lastYaw || pitch != lastPitch;
        lastYaw = yaw;
        lastPitch = pitch;
        // Cursor movement only means something with a free cursor (a screen
        // is open); in game the mouse is grabbed and look changes cover it.
        if (client.gui.screen() != null && (mouseX != lastMouseX || mouseY != lastMouseY)) {
            input = true;
        }
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        if (slot != lastSlot) {
            input = true;
        }
        lastSlot = slot;
        if (player.input != null && player.input.keyPresses != null) {
            var keys = player.input.keyPresses;
            if (keys.forward() || keys.backward() || keys.left() || keys.right()
                    || keys.jump() || keys.shift() || keys.sprint()) {
                input = true;
            }
        }
        // Polling ~140 GLFW keys every tick is wasteful; input reporting is
         // throttled to 1s anyway, so poll devices on alternate ticks.
        return input || (++detectCalls % 2 == 0 && anyDeviceDown(client));
    }

    /** Any physical key or mouse button currently held down (GLFW state). */
    private static boolean anyDeviceDown(Minecraft client) {
        long window = client.getWindow() != null ? client.getWindow().handle() : 0;
        if (window == 0) {
            return false;
        }
        for (int key : KEYS) {
            if (GLFW.glfwGetKey(window, key) == GLFW.GLFW_PRESS) {
                return true;
            }
        }
        for (int button = GLFW.GLFW_MOUSE_BUTTON_1; button <= GLFW.GLFW_MOUSE_BUTTON_8; button++) {
            if (GLFW.glfwGetMouseButton(window, button) == GLFW.GLFW_PRESS) {
                return true;
            }
        }
        return false;
    }

    private static int[] buildKeys() {
        List<Integer> keys = new ArrayList<>();
        for (int key = GLFW.GLFW_KEY_0; key <= GLFW.GLFW_KEY_9; key++) {
            keys.add(key);
        }
        for (int key = GLFW.GLFW_KEY_A; key <= GLFW.GLFW_KEY_Z; key++) {
            keys.add(key);
        }
        for (int key = GLFW.GLFW_KEY_F1; key <= GLFW.GLFW_KEY_F12; key++) {
            keys.add(key);
        }
        for (int key = GLFW.GLFW_KEY_KP_0; key <= GLFW.GLFW_KEY_KP_9; key++) {
            keys.add(key);
        }
        int[] named = {
                GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_APOSTROPHE, GLFW.GLFW_KEY_COMMA,
                GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_PERIOD, GLFW.GLFW_KEY_SLASH,
                GLFW.GLFW_KEY_SEMICOLON, GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_LEFT_BRACKET,
                GLFW.GLFW_KEY_BACKSLASH, GLFW.GLFW_KEY_RIGHT_BRACKET, GLFW.GLFW_KEY_GRAVE_ACCENT,
                GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_TAB,
                GLFW.GLFW_KEY_BACKSPACE, GLFW.GLFW_KEY_INSERT, GLFW.GLFW_KEY_DELETE,
                GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_UP,
                GLFW.GLFW_KEY_PAGE_UP, GLFW.GLFW_KEY_PAGE_DOWN, GLFW.GLFW_KEY_HOME, GLFW.GLFW_KEY_END,
                GLFW.GLFW_KEY_CAPS_LOCK, GLFW.GLFW_KEY_SCROLL_LOCK, GLFW.GLFW_KEY_NUM_LOCK,
                GLFW.GLFW_KEY_PRINT_SCREEN, GLFW.GLFW_KEY_PAUSE,
                GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_LEFT_ALT,
                GLFW.GLFW_KEY_LEFT_SUPER, GLFW.GLFW_KEY_RIGHT_SHIFT, GLFW.GLFW_KEY_RIGHT_CONTROL,
                GLFW.GLFW_KEY_RIGHT_ALT, GLFW.GLFW_KEY_RIGHT_SUPER, GLFW.GLFW_KEY_MENU,
                GLFW.GLFW_KEY_KP_DECIMAL, GLFW.GLFW_KEY_KP_DIVIDE, GLFW.GLFW_KEY_KP_MULTIPLY,
                GLFW.GLFW_KEY_KP_SUBTRACT, GLFW.GLFW_KEY_KP_ADD, GLFW.GLFW_KEY_KP_ENTER,
                GLFW.GLFW_KEY_KP_EQUAL, GLFW.GLFW_KEY_WORLD_1, GLFW.GLFW_KEY_WORLD_2,
        };
        for (int key : named) {
            keys.add(key);
        }
        return keys.stream().mapToInt(Integer::intValue).toArray();
    }
}
