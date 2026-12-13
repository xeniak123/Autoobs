package pl.autoobsidian;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.ServerList;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;

/** Automatyczne wejście na serwer po rozłączeniu: lista serwerów, /login, lobby, kompas, serce. */
public final class Rejoin {
    private Rejoin() {}

    private static int step;
    private static long t, lastAttempt, lobbyStart, nextTurn;
    private static int compassTries;
    private static ClientWorld refWorld;
    private static RegistryKey<World> refDim;

    public static void begin() {
        step = 0;
        t = Util.now();
        lastAttempt = 0;
        compassTries = 0;
        Mover.releaseAll(MinecraftClient.getInstance());
    }

    public static void tick(MinecraftClient c, Bot bot) {
        long now = Util.now();
        Config cfg = Config.I;
        boolean inWorld = c.world != null && c.player != null;
        try {
            switch (step) {
                case 0 -> { // odczekaj ustawiony czas
                    if (now - t < cfg.rejoinDelayS * 1000L) return;
                    step = inWorld ? 10 : 1;
                    t = now;
                }
                case 1 -> { // łączenie z serwerem
                    if (inWorld) { step = 10; t = now; return; }
                    if (c.currentScreen instanceof ConnectScreen && now - lastAttempt < 30_000) return;
                    if (now - lastAttempt >= 10_000) {
                        lastAttempt = now;
                        connect(c);
                    }
                }
                case 10 -> { if (inWorld && now - t >= 2500) { step = 11; } }
                case 11 -> {
                    if (cfg.password.isEmpty()) {
                        bot.lastError = "Brak hasła do /login (ustaw w zakładce Serwer)";
                    } else {
                        Util.sendCommand(c, "login " + cfg.password);
                    }
                    t = now;
                    step = 12;
                }
                case 12 -> { if (now - t >= 3000) { step = 13; lobbyStart = now; nextTurn = 0; } }
                case 13 -> lobbyWalk(c, now);
                case 14 -> clickCompass(c, now);
                case 15 -> {
                    if (c.currentScreen instanceof GenericContainerScreen gs) {
                        if (now - t > 450) clickHeart(c, gs);
                    } else if (now - t > 2500) {
                        if (++compassTries >= 4) {
                            bot.lastError = "GUI „Wybierz tryb” się nie otworzyło";
                            step = 18; t = now;
                        } else step = 14;
                    }
                }
                case 17 -> {
                    boolean changed = c.world != null && (c.world != refWorld || c.world.getRegistryKey() != refDim);
                    if (changed || now - t > 20_000) { step = 18; t = now; }
                }
                case 18 -> {
                    if (inWorld && now - t >= 3500) { Mover.releaseAll(c); bot.afterRejoin(); }
                }
                default -> { }
            }
        } catch (Throwable e) {
            e.printStackTrace();
            bot.lastError = "Rejoin: " + e.getMessage();
        }
    }

    private static void connect(MinecraftClient c) {
        ServerInfo target = null;
        ServerList list = new ServerList(c);
        list.loadFile();
        for (int i = 0; i < list.size(); i++) {
            ServerInfo si = list.get(i);
            if ((si.name != null && si.name.toLowerCase().contains("anarchia"))
                    || (si.address != null && si.address.toLowerCase().contains("anarchia"))) {
                target = si;
                break;
            }
        }
        if (target == null) target = new ServerInfo("anarchia", Config.I.serverAddress, ServerInfo.ServerType.OTHER);
        ConnectScreen.connect(new MultiplayerScreen(new TitleScreen()), c, ServerAddress.parse(target.address),
                target, false, null);
    }

    /** Sprint, ciągłe skakanie i gwałtowne ruchy głową. */
    private static void lobbyWalk(MinecraftClient c, long now) {
        ClientPlayerEntity p = c.player;
        if (p == null) return;
        if (c.currentScreen != null) return;
        if (now - lobbyStart >= Config.I.lobbyWalkMs) {
            Mover.releaseAll(c);
            step = 14;
            return;
        }
        c.options.forwardKey.setPressed(true);
        c.options.sprintKey.setPressed(true);
        c.options.jumpKey.setPressed(true);
        if (now >= nextTurn) {
            p.setYaw(p.getYaw() + Util.rand(-80, 80));
            p.setPitch(Math.max(-30, Math.min(40, p.getPitch() + Util.rand(-20, 20))));
            nextTurn = now + Util.rand(150, 400);
        }
    }

    private static void clickCompass(MinecraftClient c, long now) {
        ClientPlayerEntity p = c.player;
        if (p == null) return;
        int slot = Config.I.compassSlot - 1;
        for (int i = 0; i < 9; i++) {
            if (p.getInventory().getStack(i).isOf(Items.COMPASS)) { slot = i; break; }
        }
        Util.setSelectedSlot(p, slot);
        c.interactionManager.interactItem(p, Hand.MAIN_HAND);
        t = now;
        step = 15;
    }

    private static void clickHeart(MinecraftClient c, GenericContainerScreen gs) {
        GenericContainerScreenHandler h = gs.getScreenHandler();
        int size = h.getRows() * 9;
        int heart = Config.I.heartSlot;
        for (int i = 0; i < size; i++) {
            ItemStack s = h.getSlot(i).getStack();
            if (s.isOf(Items.ELYTRA) && i > 0) { heart = i - 1; break; } // serce: bezpośrednio na lewo od elytry
        }
        if (heart >= size) heart = Math.min(2, size - 1);
        refWorld = c.world;
        refDim = c.world.getRegistryKey();
        c.interactionManager.clickSlot(h.syncId, heart, 0, SlotActionType.PICKUP, c.player);
        t = Util.now();
        step = 17;
    }
}
