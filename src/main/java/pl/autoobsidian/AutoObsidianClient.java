package pl.autoobsidian;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/** Punkt wejścia moda (tylko klient). */
public class AutoObsidianClient implements ClientModInitializer {
    public static KeyBinding openKey;

    @Override
    public void onInitializeClient() {
        Config.load();
        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autoobsidian.panel", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "category.autoobsidian"));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            try {
                while (openKey.wasPressed()) openPanel(client);
                Bot.I.tick(client);
            } catch (Throwable t) {
                Bot.I.crash(t);
            }
        });
        HudRenderCallback.EVENT.register(Hud::render);
        ChatLog.register();
        GuiHooks.register();
        ClientLifecycleEvents.CLIENT_STOPPING.register(c -> Config.save());
    }

    /** Otwiera panel (także z okna rynku/domków – wtedy najpierw poprawnie zamyka kontener). */
    public static void openPanel(MinecraftClient c) {
        if (c.currentScreen instanceof PanelScreen) return;
        if (c.currentScreen instanceof GenericContainerScreen && c.player != null) {
            c.player.closeHandledScreen();
        }
        c.setScreen(new PanelScreen());
    }
}
