package pl.autoobsidian;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/**
 * Hooki na okna kontenerów: klawisz K w oknie rynku / domków, numery slotów w „Twoje domki”
 * oraz zapamiętywanie klikniętego slotu home (bez wykonywania teleportu).
 */
public final class GuiHooks {
    private GuiHooks() {}

    public static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof GenericContainerScreen gs)) return;

            ScreenKeyboardEvents.afterKeyPress(screen).register((s, key, scancode, mods) -> {
                if (AutoObsidianClient.openKey.matchesKey(key, scancode) || key == GLFW.GLFW_KEY_K) {
                    AutoObsidianClient.openPanel(MinecraftClient.getInstance());
                }
            });

            ScreenMouseEvents.allowMouseClick(screen).register((s, mx, my, button) -> {
                if (!Bot.I.learnHome || button != 0) return true;
                int idx = slotAt(gs, mx, my);
                if (idx < 0) return true;
                Config.I.bedSlot = idx;
                Config.save();
                Bot.I.learnHome = false;
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.player != null) {
                    mc.player.sendMessage(Text.literal("§a[AutoObsidian] Zapamiętano slot home: " + idx), false);
                    mc.player.closeHandledScreen();
                }
                return false; // anuluj kliknięcie – bez teleportu
            });

            ScreenEvents.afterRender(screen).register((s, ctx, mx, my, delta) -> {
                String title = s.getTitle().getString().toLowerCase();
                if (title.contains("domk") || Bot.I.learnHome) drawSlotNumbers(ctx, gs);
            });
        });
    }

    // Okno kontenera: szerokość 176, wysokość 114 + rzędy*18; sloty kontenera mają x=8+col*18, y=18+row*18.
    private static int originX(Screen s) { return (s.width - 176) / 2; }
    private static int originY(Screen s, int rows) { return (s.height - (114 + rows * 18)) / 2; }

    private static int slotAt(GenericContainerScreen gs, double mx, double my) {
        GenericContainerScreenHandler h = gs.getScreenHandler();
        int ox = originX(gs), oy = originY(gs, h.getRows());
        int size = h.getRows() * 9;
        for (int i = 0; i < size; i++) {
            Slot sl = h.getSlot(i);
            if (mx >= ox + sl.x && mx < ox + sl.x + 16 && my >= oy + sl.y && my < oy + sl.y + 16) return i;
        }
        return -1;
    }

    private static void drawSlotNumbers(DrawContext ctx, GenericContainerScreen gs) {
        GenericContainerScreenHandler h = gs.getScreenHandler();
        int ox = originX(gs), oy = originY(gs, h.getRows());
        int size = h.getRows() * 9;
        MinecraftClient mc = MinecraftClient.getInstance();
        ctx.getMatrices().push();
        ctx.getMatrices().translate(0, 0, 400);
        for (int i = 0; i < size; i++) {
            Slot sl = h.getSlot(i);
            if (sl.getStack().isEmpty()) continue;
            int color = i == Config.I.bedSlot ? 0xFF55FF55 : 0xFFFFFF55;
            ctx.drawText(mc.textRenderer, String.valueOf(i), ox + sl.x, oy + sl.y, color, true);
        }
        ctx.getMatrices().pop();
    }
}
