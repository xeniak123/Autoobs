package pl.autoobsidian;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

/** Pasek statusu nad ekranem podczas pracy bota. */
public final class Hud {
    private Hud() {}

    public static void render(DrawContext ctx, RenderTickCounter tick) {
        Bot b = Bot.I;
        if (!b.running) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options.hudHidden) return;
        String text = "AutoObsidian  |  " + b.status.label
                + (b.detail.isEmpty() ? "" : "  |  " + b.detail)
                + "  |  wykopane: " + b.minedSession + "  |  cykle: " + b.cyclesSession;
        int w = mc.textRenderer.getWidth(text) + 16;
        int x = (ctx.getScaledWindowWidth() - w) / 2;
        ctx.fill(x, 4, x + w, 20, 0xCC101014);
        ctx.fill(x, 4, x + 3, 20, b.status.color);
        ctx.drawText(mc.textRenderer, text, x + 8, 8, 0xFFFFFFFF, true);
    }
}
