package pl.autoobsidian;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.screen.narration.NarrationPart;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Panel sterowania (klawisz K): ciemny, nowoczesny, z menu bocznym i pięcioma zakładkami. */
public class PanelScreen extends Screen {
    private static final int BG = 0xF0121216, SIDE = 0xFF0C0C10, CARD = 0xFF1B1B22, ACCENT = 0xFF3FA9F5;
    private static final int TXT = 0xFFE8E8EC, MUTED = 0xFF9AA0A6, GREEN = 0xFF2E9E5B, RED = 0xFFC0392B, BTN = 0xFF2A2A34;

    private static int tab = 0;
    private int px, py, pw, ph;
    private final int sideW = 124;
    private int cx, cw;

    private record Line(int x, int y, Supplier<String> text, Supplier<Integer> color) {}

    private final List<Line> lines = new ArrayList<>();

    public PanelScreen() {
        super(Text.literal("AutoObsidian"));
    }

    // ---------------------------------------------------------------- widgety
    private static class Flat extends ClickableWidget {
        private final Supplier<String> label;
        private final Runnable action;
        private final int base;
        boolean selected;

        Flat(int x, int y, int w, int h, Supplier<String> label, int base, Runnable action) {
            super(x, y, w, h, Text.empty());
            this.label = label;
            this.base = base;
            this.action = action;
        }

        @Override
        protected void renderWidget(DrawContext c, int mx, int my, float d) {
            int col = selected ? ACCENT : base;
            if (isHovered() && !selected) col = lighten(col);
            c.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), col);
            var tr = MinecraftClient.getInstance().textRenderer;
            String s = label.get();
            c.drawText(tr, s, getX() + (getWidth() - tr.getWidth(s)) / 2, getY() + (getHeight() - 8) / 2, 0xFFFFFFFF, false);
        }

        @Override
        public void onClick(double x, double y) {
            action.run();
        }

        @Override
        protected void appendClickableNarrations(NarrationMessageBuilder b) {
            b.put(NarrationPart.TITLE, getMessage());
        }
    }

    private static int lighten(int c) {
        int r = Math.min(255, ((c >> 16) & 255) + 22), g = Math.min(255, ((c >> 8) & 255) + 22), b = Math.min(255, (c & 255) + 22);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private Flat btn(int x, int y, int w, int h, Supplier<String> label, int color, Runnable r) {
        return addDrawableChild(new Flat(x, y, w, h, label, color, r));
    }

    private void text(int x, int y, Supplier<String> s, int color) {
        lines.add(new Line(x, y, s, () -> color));
    }

    // ---------------------------------------------------------------- układ
    @Override
    protected void init() {
        lines.clear();
        pw = Math.min(width - 16, 660);
        ph = Math.min(height - 16, 400);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        cx = px + sideW + 14;
        cw = pw - sideW - 28;

        String[] names = {"Panel", "Statystyki", "Ustawienia", "Serwer", "Przetrwanie"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            Flat f = btn(px + 8, py + 52 + i * 28, sideW - 16, 24, () -> names[idx], BTN, () -> {
                tab = idx;
                clearAndInit();
            });
            f.selected = (i == tab);
        }
        switch (tab) {
            case 0 -> buildPanel();
            case 1 -> buildStats();
            case 2 -> buildSettings();
            case 3 -> buildServer();
            default -> buildSurvival();
        }
    }

    private void buildPanel() {
        Bot b = Bot.I;
        MinecraftClient mc = MinecraftClient.getInstance();
        int y = py + 14;
        btn(cx, y, 110, 26, () -> "START", GREEN, () -> { b.start(mc); });
        btn(cx + 118, y, 110, 26, () -> "STOP", RED, () -> b.stop(null));
        text(cx + 240, y + 9, () -> "Status: " + b.status.label, 0);
        // kolorowy status – własna linia rysowana w render()
        y += 40;
        text(cx, y, () -> b.detail.isEmpty() ? "" : b.detail, MUTED);
        y += 16;
        text(cx, y, () -> Config.I.spawnSet
                ? "Spawn: " + Config.I.spawnX + " " + Config.I.spawnY + " " + Config.I.spawnZ : "Spawn: nie ustawiony", TXT);
        text(cx + 230, y, () -> "Slot home: " + Config.I.bedSlot, TXT);
        y += 16;
        text(cx, y, () -> "Wykopane: " + b.minedSession + "   Cykle: " + b.cyclesSession
                + "   Wystawione: " + b.listedSession + "   Na rynku: " + Config.I.activeListings + "/" + Config.I.maxListings, TXT);
        y += 16;
        text(cx, y, () -> String.format("Wykopane na godzinę: %.0f", b.perHour()), TXT);
        y += 16;
        text(cx, y, () -> "Ostatni błąd: " + (b.lastError.isEmpty() ? "—" : b.lastError), 0xFFF28B82);
        y += 30;
        btn(cx, y, 150, 24, () -> "Ustaw spawn", BTN, () -> {
            if (mc.player != null) {
                var bp = mc.player.getBlockPos().down();
                Config.I.spawnSet = true;
                Config.I.spawnX = bp.getX();
                Config.I.spawnY = bp.getY();
                Config.I.spawnZ = bp.getZ();
                Config.save();
            }
        });
        btn(cx + 158, y, 170, 24, () -> b.learnHome ? "Kliknij slot w GUI…" : "Zapamiętaj slot home", BTN, () -> {
            if (mc.player == null) return;
            b.learnHome = true;
            b.learnUntil = Util.now() + 20_000;
            mc.setScreen(null);
            Util.sendCommand(mc, Config.I.homeCommand);
        });
        y += 34;
        btn(cx, y, 210, 24, () -> "Auto-wystawianie: " + (Config.I.listEnabled ? "WŁĄCZONE" : "wyłączone"),
                BTN, () -> { Config.I.listEnabled = !Config.I.listEnabled; Config.save(); });
        text(cx + 222, y + 8, () -> "Cena:", MUTED);
        TextFieldWidget price = new TextFieldWidget(textRenderer, cx + 258, y, 70, 24, Text.literal("cena"));
        price.setText(Config.I.price);
        price.setMaxLength(9);
        price.setTextPredicate(s -> s.matches("\\d*"));
        price.setChangedListener(s -> { if (!s.isEmpty()) { Config.I.price = s; Config.save(); } });
        addDrawableChild(price);
        y += 34;
        btn(cx, y, 210, 22, () -> "Zeruj licznik rynku (" + Config.I.activeListings + "/" + Config.I.maxListings + ")", BTN,
                () -> { Config.I.activeListings = 0; Config.save(); });
        text(cx + 222, y + 7, () -> "(serwer: maks. 3 przedmioty)", MUTED);
    }

    private void buildStats() {
        Bot b = Bot.I;
        int y = py + 18;
        text(cx, y, () -> "Czas pracy: " + fmtTime(b.runMs), TXT); y += 20;
        text(cx, y, () -> "Wykopany obsydian (od włączenia): " + b.minedSession, TXT); y += 20;
        text(cx, y, () -> String.format("Średnio na godzinę: %.0f", b.perHour()), TXT); y += 20;
        text(cx, y, () -> "Cykle: " + b.cyclesSession, TXT); y += 20;
        text(cx, y, () -> String.format("Średni czas cyklu: %.1f s", b.avgCycleSec()), TXT); y += 20;
        text(cx, y, () -> String.format("Obsydian na cykl: %.1f",
                b.cyclesSession == 0 ? 0.0 : (double) b.minedSession / b.cyclesSession), TXT); y += 20;
        text(cx, y, () -> "Suma od instalacji: " + Config.I.totalMined + " bl., " + Config.I.totalCycles + " cykli", TXT); y += 20;
        text(cx, y, () -> "Wystawione stosy: " + b.listedSession + " (łącznie " + Config.I.totalListed + ")", TXT); y += 20;
        text(cx, y, () -> "Ostatni błąd: " + (b.lastError.isEmpty() ? "—" : b.lastError), 0xFFF28B82);
    }

    private static String fmtTime(long ms) {
        long s = ms / 1000;
        return String.format("%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
    }

    // --- wiersze ustawień ---
    private void stepper(int x, int y, int w, String label, Supplier<Double> get, Consumer<Double> set,
                         double min, double max, double step, String fmt) {
        text(x, y + 7, () -> label, TXT);
        btn(x + w - 92, y, 22, 22, () -> "-", BTN, () -> { set.accept(Math.max(min, round(get.get() - step))); Config.save(); });
        text(x + w - 66, y + 7, () -> String.format(fmt, get.get()), ACCENT_TXT);
        btn(x + w - 22, y, 22, 22, () -> "+", BTN, () -> { set.accept(Math.min(max, round(get.get() + step))); Config.save(); });
    }

    private static final int ACCENT_TXT = 0xFF7CC4FF;

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private void intStepper(int x, int y, int w, String label, Supplier<Integer> get, Consumer<Integer> set,
                            int min, int max, int step) {
        stepper(x, y, w, label, () -> (double) get.get(), v -> set.accept((int) Math.round(v)), min, max, step, "%.0f");
    }

    private void toggle(int x, int y, int w, String label, Supplier<Boolean> get, Consumer<Boolean> set) {
        btn(x, y, w, 22, () -> label + ": " + (get.get() ? "TAK" : "NIE"), BTN, () -> { set.accept(!get.get()); Config.save(); });
    }

    private TextFieldWidget field(int x, int y, int w, String label, String value, Consumer<String> set, boolean password) {
        text(x, y - 11, () -> label, MUTED);
        TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, 20, Text.literal(label));
        f.setMaxLength(64);
        f.setText(value);
        if (password) {
            f.setRenderTextProvider((s, i) -> OrderedText.styledForwardsVisitedString("•".repeat(s.length()), Style.EMPTY));
        }
        f.setChangedListener(s -> { set.accept(s); Config.save(); });
        return addDrawableChild(f);
    }

    private void buildSettings() {
        Config c = Config.I;
        int colW = (cw - 12) / 2;
        int x1 = cx, x2 = cx + colW + 12;
        int y = py + 28;
        field(x1, y, colW, "Komenda home", c.homeCommand, s -> { if (!s.isBlank()) c.homeCommand = s; }, false);
        intStepper(x2, y - 1, colW, "Slot łóżka", () -> c.bedSlot, v -> c.bedSlot = v, 0, 53, 1);
        y += 30;
        intStepper(x1, y, colW, "Po teleporcie (ms)", () -> c.postTpWaitMs, v -> c.postTpWaitMs = v, 200, 5000, 100);
        intStepper(x2, y, colW, "W Netherze (ms)", () -> c.netherWaitMs, v -> c.netherWaitMs = v, 200, 5000, 100);
        y += 28;
        intStepper(x1, y, colW, "Limit teleportu (s)", () -> c.tpTimeoutS, v -> c.tpTimeoutS = v, 5, 60, 1);
        intStepper(x2, y, colW, "Promień portalu", () -> c.portalRadius, v -> c.portalRadius = v, 8, 48, 2);
        y += 28;
        intStepper(x1, y, colW, "Min. zdrowie", () -> c.minHealth, v -> c.minHealth = v, 2, 19, 1);
        stepper(x2, y, colW, "Płynność głowy", () -> c.smooth, v -> c.smooth = v, 0.1, 0.6, 0.05, "%.2f");
        y += 28;
        intStepper(x1, y, colW, "Maks. pauza (ms)", () -> c.maxPauseMs, v -> c.maxPauseMs = v, 0, 2000, 50);
        intStepper(x2, y, colW, "Slot kilofa (1-9)", () -> c.pickSlot, v -> c.pickSlot = v, 1, 9, 1);
        y += 28;
        intStepper(x1, y, colW, "Ponowienia po błędzie", () -> c.maxRetries, v -> c.maxRetries = v, 0, 10, 1);
        toggle(x2, y, colW, "Sprint", () -> c.sprint, v -> c.sprint = v);
    }

    private void buildServer() {
        Config c = Config.I;
        int y = py + 14;
        toggle(cx, y, 260, "Auto-wejście na serwer", () -> c.autoJoin, v -> c.autoJoin = v);
        y += 44;
        field(cx, y, 260, "Hasło do /login (zapis lokalnie w configu)", c.password, s -> c.password = s, true);
        y += 40;
        field(cx, y, 260, "Adres serwera (gdy brak wpisu „anarchia” na liście)", c.serverAddress, s -> { if (!s.isBlank()) c.serverAddress = s; }, false);
        y += 30;
        int colW = (cw - 12) / 2;
        intStepper(cx, y, colW, "Opóźnienie (s)", () -> c.rejoinDelayS, v -> c.rejoinDelayS = v, 1, 120, 1);
        intStepper(cx + colW + 12, y, colW, "Slot kompasu (1-9)", () -> c.compassSlot, v -> c.compassSlot = v, 1, 9, 1);
        y += 28;
        intStepper(cx, y, colW, "Slot serca (zapas)", () -> c.heartSlot, v -> c.heartSlot = v, 0, 8, 1);
        intStepper(cx + colW + 12, y, colW, "Chodzenie w lobby (ms)", () -> c.lobbyWalkMs, v -> c.lobbyWalkMs = v, 500, 6000, 100);
    }

    private void buildSurvival() {
        Config c = Config.I;
        int w = Math.min(cw, 340);
        int y = py + 16;
        toggle(cx, y, w, "Naprawa kilofa (Mending)", () -> c.repairEnabled, v -> c.repairEnabled = v);
        y += 28;
        intStepper(cx, y, w, "Próg naprawy (% wytrzymałości)", () -> c.repairPercent, v -> c.repairPercent = v, 5, 90, 5);
        y += 40;
        toggle(cx, y, w, "Jedzenie", () -> c.eatEnabled, v -> c.eatEnabled = v);
        y += 28;
        intStepper(cx, y, w, "Jedz, gdy głód ≤", () -> c.eatBelow, v -> c.eatBelow = v, 1, 19, 1);
        y += 28;
        intStepper(cx, y, w, "Jedz do poziomu", () -> c.eatTo, v -> c.eatTo = v, 2, 20, 1);
        y += 40;
        toggle(cx, y, w, "Wyjście po obrażeniach od gasta/piglina", () -> c.fleeEnabled, v -> c.fleeEnabled = v);
    }

    // ---------------------------------------------------------------- rysowanie
    @Override
    public void renderBackground(DrawContext ctx, int mx, int my, float delta) {
        // własne tło rysujemy w render()
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        ctx.fill(0, 0, width, height, 0x99000000);
        ctx.fill(px, py, px + pw, py + ph, BG);
        ctx.fill(px, py, px + sideW, py + ph, SIDE);
        ctx.fill(px, py, px + pw, py + 2, ACCENT);
        ctx.drawText(textRenderer, "AutoObsidian", px + 12, py + 14, 0xFFFFFFFF, true);
        ctx.drawText(textRenderer, "anarchia.gg", px + 12, py + 28, MUTED, false);
        ctx.drawBorder(px, py, pw, ph, 0xFF2A2A34);

        for (Line l : lines) {
            String s = l.text().get();
            int col = l.color().get();
            if (col == 0) { // linia statusu – kolor zależny od stanu bota
                ctx.drawText(textRenderer, s, l.x(), l.y(), Bot.I.status.color, true);
            } else {
                ctx.drawText(textRenderer, s, l.x(), l.y(), col, false);
            }
        }
        super.render(ctx, mx, my, delta);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
