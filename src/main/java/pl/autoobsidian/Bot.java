package pl.autoobsidian;

import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;

/** Maszyna stanów bota: główna pętla Overworld -> Nether -> kopanie ramy -> /home. */
public final class Bot {
    public static final Bot I = new Bot();

    // ---- stan publiczny (dla GUI) ----
    public boolean running = false;
    public Status status = Status.ZATRZYMANY;
    public String detail = "";
    public String lastError = "";
    public boolean learnHome = false;
    public long learnUntil = 0;

    // ---- statystyki sesji ----
    public int minedSession = 0;
    public int cyclesSession = 0;
    public int listedSession = 0;
    public long runMs = 0;
    public long cycleTotalMs = 0;
    private long cycleStart = 0;
    private int minedThisCycle = 0;

    // ---- wewnętrzne ----
    private long phaseStart, stepStart, lastTick, nullSince, dimChangeAt;
    private int step;
    private RegistryKey<World> lastDim;
    private ClientWorld lastWorld;
    private int errorStreak;
    private boolean cycleInProgress;
    public String fleeReason = null;

    private final Mover mover = new Mover();

    // teleport
    private RegistryKey<World> tpDim;
    private ClientWorld tpWorld;
    private Vec3d tpPos = Vec3d.ZERO;
    private int tpAttempts;

    // portal
    private Vec3d portalTarget, portalWaypoint, exitTarget;

    // kopanie
    private List<BlockPos> frame = new ArrayList<>();
    private final Set<BlockPos> skipped = new HashSet<>();
    private final List<BlockPos> minedPositions = new ArrayList<>();
    private int frameMinY;
    private BlockPos target;
    private Aim.Point basePoint;
    private Vec3d aimPoint;
    private long nextJitter, pauseUntil, airSince, approachStart;
    private int missTicks;
    private int obsidianBefore;

    // zbieranie
    private final Set<Integer> badItems = new HashSet<>();
    private int itemId = -1;
    private long itemStart;
    private int revisitPass;
    private final Deque<BlockPos> revisit = new ArrayDeque<>();
    private long collectIdleSince;

    // jedzenie / naprawa / rynek
    private int eatGuard;
    private boolean pickInOffhand;
    private int repairBottleSlot = -1;
    private long lastThrow;
    private int listSlot = -1;
    private long listMark;
    private int listBefore;

    public double perHour() {
        return runMs <= 0 ? 0 : minedSession * 3_600_000.0 / runMs;
    }

    public double avgCycleSec() {
        return cyclesSession == 0 ? 0 : cycleTotalMs / 1000.0 / cyclesSession;
    }

    // ===================================================================
    // Start / stop
    // ===================================================================
    public void start(MinecraftClient c) {
        if (running) return;
        if (c.world == null || c.player == null) {
            lastError = "Wejdź najpierw do świata.";
            return;
        }
        running = true;
        minedSession = 0;
        cyclesSession = 0;
        listedSession = 0;
        runMs = 0;
        cycleTotalMs = 0;
        errorStreak = 0;
        tpAttempts = 0;
        fleeReason = null;
        lastTick = 0;
        lastError = "";
        cycleStart = Util.now();
        if (Util.isOverworld(c.world)) enter(Status.CZEKAM_PO_TELEPORCIE);
        else enter(Status.WPISUJE_HOME);
    }

    public void stop(String reason) {
        MinecraftClient c = MinecraftClient.getInstance();
        running = false;
        restoreRepair(c);
        Mover.releaseAll(c);
        try {
            if (c.interactionManager != null) c.interactionManager.cancelBlockBreaking();
        } catch (Throwable ignored) {
        }
        if (reason != null && !reason.isEmpty()) {
            lastError = reason;
            status = Status.BLAD;
            if (c.player != null) c.player.sendMessage(net.minecraft.text.Text.literal("§c[AutoObsidian] Zatrzymano: " + reason), false);
        } else {
            status = Status.ZATRZYMANY;
        }
        detail = "";
        Config.save();
    }

    /** Wyjątek w ticku -> traktujemy jak błąd naprawialny. */
    public void crash(Throwable t) {
        t.printStackTrace();
        if (running) fail("Wyjątek: " + t.getClass().getSimpleName() + " " + t.getMessage());
    }

    private void enter(Status s) {
        status = s;
        phaseStart = Util.now();
        stepStart = phaseStart;
        step = 0;
        detail = "";
    }

    /** Błąd naprawialny: /home i od nowa; po przekroczeniu limitu stop. */
    private void fail(String msg) {
        lastError = msg;
        MinecraftClient c = MinecraftClient.getInstance();
        Mover.releaseAll(c);
        errorStreak++;
        if (errorStreak > Config.I.maxRetries) {
            stop(msg + " (limit ponowień)");
            return;
        }
        tpAttempts = 0;
        enter(Status.WPISUJE_HOME);
    }

    /** Wyjście z serwera (zagrożenie). Przy auto-wejściu bot od razu przechodzi w ponowne łączenie. */
    public void leaveServer(MinecraftClient c, String reason) {
        lastError = reason;
        Mover.releaseAll(c);
        try {
            if (c.getNetworkHandler() != null) {
                c.getNetworkHandler().getConnection().disconnect(net.minecraft.text.Text.literal("[AutoObsidian] " + reason));
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
        if (Config.I.autoJoin) {
            Rejoin.begin();
            enter(Status.PONOWNE_WEJSCIE);
        } else {
            stop(reason);
        }
    }

    public void afterRejoin() {
        errorStreak = 0;
        tpAttempts = 0;
        cycleInProgress = false;
        enter(Status.WPISUJE_HOME);
    }

    public void onChat(String s) {
        // heurystyka: informacja o sprzedaży obsydianu zwalnia miejsce na rynku
        String l = s.toLowerCase();
        if (l.contains("obsydian") && (l.contains("sprzedan") || l.contains("kupi"))) {
            if (Config.I.activeListings > 0) Config.I.activeListings--;
        }
    }

    // ===================================================================
    // Główny tick
    // ===================================================================
    public void tick(MinecraftClient c) {
        long now = Util.now();
        long dt = lastTick == 0 ? 50 : Math.min(now - lastTick, 500);
        lastTick = now;
        if (learnHome && now > learnUntil) learnHome = false;
        if (!running) return;
        runMs += dt;

        if (status == Status.PONOWNE_WEJSCIE) {
            Rejoin.tick(c, this);
            return;
        }

        if (c.world == null || c.player == null) {
            if (nullSince == 0) nullSince = now;
            if (now - nullSince > 2500) {
                if (Config.I.autoJoin) {
                    Rejoin.begin();
                    enter(Status.PONOWNE_WEJSCIE);
                } else {
                    stop(fleeReason != null ? fleeReason : "Rozłączono z serwerem");
                }
            }
            return;
        }
        nullSince = 0;

        // śledzenie zmiany wymiaru/świata
        RegistryKey<World> dim = c.world.getRegistryKey();
        if (dim != lastDim || c.world != lastWorld) {
            lastDim = dim;
            lastWorld = c.world;
            dimChangeAt = now;
            Threat.reset();
        }

        if (c.currentScreen instanceof DeathScreen || c.player.isDead()) {
            stop("Śmierć gracza");
            return;
        }
        if (Threat.check(c, this)) return;
        if (now - dimChangeAt > 4000 && c.player.getHealth() < Config.I.minHealth) {
            stop("Zdrowie poniżej " + Config.I.minHealth + " (" + (int) c.player.getHealth() + ")");
            return;
        }

        if (c.currentScreen != null && !screenAllowed(c)) {
            Mover.releaseAll(c);
            phaseStart += dt;
            stepStart += dt;
            return; // inne okno: tylko wstrzymaj
        }

        switch (status) {
            case CZEKAM_PO_TELEPORCIE -> tickAfterTp(c, now);
            case JEM -> tickEat(c, now);
            case NAPRAWIAM -> tickRepair(c, now);
            case WYSTAWIAM -> tickList(c, now);
            case IDE_DO_PORTALU -> tickGoPortal(c, now);
            case PRZECHODZE_PRZEZ_PORTAL -> tickInPortal(c, now);
            case WYCHODZE_Z_PORTALU -> tickExitPortal(c, now);
            case SZUKAM_PORTALU -> tickFindFrame(c, now);
            case KOPIE -> tickMine(c, now);
            case ZBIERAM -> tickCollect(c, now);
            case WPISUJE_HOME -> tickHomeCmd(c, now);
            case WYBIERAM_HOME -> tickHomeGui(c, now);
            case CZEKAM_NA_TELEPORT -> tickWaitTp(c, now);
            default -> { }
        }
    }

    private boolean screenAllowed(MinecraftClient c) {
        return (status == Status.WPISUJE_HOME || status == Status.WYBIERAM_HOME || status == Status.CZEKAM_NA_TELEPORT)
                && c.currentScreen instanceof GenericContainerScreen;
    }

    // ===================================================================
    // Po teleporcie
    // ===================================================================
    private void tickAfterTp(MinecraftClient c, long now) {
        Mover.releaseAll(c);
        boolean nether = Util.isNether(c.world);
        long wait = nether ? Config.I.netherWaitMs : Config.I.postTpWaitMs;
        if (now - phaseStart < wait) return;
        if (nether) {
            enter(Status.WYCHODZE_Z_PORTALU);
        } else if (Util.isOverworld(c.world)) {
            if (cycleInProgress) {
                cycleInProgress = false;
                cyclesSession++;
                Config.I.totalCycles++;
                cycleTotalMs += now - cycleStart;
                errorStreak = 0;
                Config.save();
            }
            cycleStart = now;
            minedThisCycle = 0;
            eatGuard = 0;
            enter(Status.JEM);
        } else {
            enter(Status.WPISUJE_HOME);
        }
    }

    // ===================================================================
    // Pomocnicze: ekwipunek
    // ===================================================================
    private static boolean isGoodPick(ItemStack s) {
        return s.isOf(Items.DIAMOND_PICKAXE) || s.isOf(Items.NETHERITE_PICKAXE);
    }

    private void click(MinecraftClient c, int slotId, int button, SlotActionType type) {
        c.interactionManager.clickSlot(0, slotId, button, type, c.player);
    }

    /** Wybiera kilof w slocie z configu (awaryjnie inny kilof). false = brak kilofa. */
    private boolean ensurePick(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        int want = Config.I.pickSlot - 1;
        if (isGoodPick(p.getInventory().getStack(want))) {
            if (Util.getSelectedSlot(p) != want) Util.setSelectedSlot(p, want);
            return true;
        }
        for (int i = 0; i < 9; i++) {
            if (isGoodPick(p.getInventory().getStack(i))) {
                Util.setSelectedSlot(p, i);
                return true;
            }
        }
        for (int i = 9; i < 36; i++) {
            if (isGoodPick(p.getInventory().getStack(i))) {
                click(c, Util.screenSlot(i), want, SlotActionType.SWAP);
                Util.setSelectedSlot(p, want);
                return true;
            }
        }
        return false;
    }

    private ItemStack pickStack(MinecraftClient c) {
        ItemStack s = c.player.getInventory().getStack(Util.getSelectedSlot(c.player));
        return s;
    }

    private int durabilityLeft(ItemStack s) {
        return s.getMaxDamage() - s.getDamage();
    }

    private int spareHotbar(ClientPlayerEntity p, int... exclude) {
        outer:
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 8; i >= 0; i--) {
                for (int e : exclude) if (e == i) continue outer;
                ItemStack s = p.getInventory().getStack(i);
                if (i == Config.I.pickSlot - 1) continue;
                if (pass == 0 && !s.isEmpty()) continue;
                if (pass == 1 && s.contains(DataComponentTypes.FOOD)) continue;
                return i;
            }
        }
        return -1;
    }

    private boolean inventoryFull(ClientPlayerEntity p) {
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (s.isEmpty()) return false;
            if (s.isOf(Items.OBSIDIAN) && s.getCount() < s.getMaxCount()) return false;
        }
        return true;
    }

    // ===================================================================
    // Jedzenie
    // ===================================================================
    private int findFood(ClientPlayerEntity p, boolean allowGolden) {
        int best = -1, bestN = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (s.isEmpty() || !s.contains(DataComponentTypes.FOOD)) continue;
            Item it = s.getItem();
            if (it == Items.ROTTEN_FLESH || it == Items.SPIDER_EYE || it == Items.POISONOUS_POTATO
                    || it == Items.PUFFERFISH || it == Items.CHORUS_FRUIT || it == Items.SUSPICIOUS_STEW) continue;
            boolean golden = it == Items.GOLDEN_APPLE || it == Items.ENCHANTED_GOLDEN_APPLE;
            if (golden != allowGolden) continue;
            int n = s.get(DataComponentTypes.FOOD).nutrition();
            if (n > bestN) {
                bestN = n;
                best = i;
            }
        }
        return best;
    }

    private void tickEat(MinecraftClient c, long now) {
        ClientPlayerEntity p = c.player;
        Config cfg = Config.I;
        int hunger = p.getHungerManager().getFoodLevel();
        if (step == 0) {
            if (!cfg.eatEnabled || hunger > cfg.eatBelow || eatGuard > 12) {
                Mover.releaseAll(c);
                enter(Status.NAPRAWIAM);
                return;
            }
            int f = findFood(p, false);
            if (f < 0) f = findFood(p, true);
            if (f < 0) {
                lastError = "Brak jedzenia na pasku";
                enter(Status.NAPRAWIAM);
                return;
            }
            Util.setSelectedSlot(p, f);
            eatGuard++;
            step = 1;
            stepStart = now;
            detail = "Głód: " + hunger;
        } else {
            ItemStack held = p.getInventory().getStack(Util.getSelectedSlot(p));
            if (hunger >= cfg.eatTo || held.isEmpty() || !held.contains(DataComponentTypes.FOOD)
                    || now - stepStart > 9000) {
                c.options.useKey.setPressed(false);
                step = 0;
                if (hunger >= cfg.eatTo) enter(Status.NAPRAWIAM);
                return;
            }
            c.options.useKey.setPressed(true);
        }
    }

    // ===================================================================
    // Naprawa kilofa (Mending + butelki z expem)
    // ===================================================================
    private boolean hasMending(ItemStack s) {
        for (RegistryEntry<Enchantment> e : s.getEnchantments().getEnchantments()) {
            if (e.matchesKey(Enchantments.MENDING)) return true;
        }
        return false;
    }

    private void tickRepair(MinecraftClient c, long now) {
        ClientPlayerEntity p = c.player;
        Config cfg = Config.I;
        int ps = cfg.pickSlot - 1;
        switch (step) {
            case 0 -> {
                ItemStack pick = p.getInventory().getStack(ps);
                if (!cfg.repairEnabled || !isGoodPick(pick) || !hasMending(pick)
                        || Util.count(p, Items.EXPERIENCE_BOTTLE) == 0) {
                    enter(Status.WYSTAWIAM);
                    return;
                }
                int pct = durabilityLeft(pick) * 100 / Math.max(1, pick.getMaxDamage());
                if (pct > cfg.repairPercent || pick.getDamage() == 0) {
                    enter(Status.WYSTAWIAM);
                    return;
                }
                detail = "Wytrzymałość: " + pct + "%";
                // butelki na pasek (slot inny niż kilof)
                int src = -1;
                for (int i = 0; i < 36; i++) {
                    if (p.getInventory().getStack(i).isOf(Items.EXPERIENCE_BOTTLE)) { src = i; break; }
                }
                if (src >= 0 && src < 9 && src != ps) {
                    repairBottleSlot = src;
                } else {
                    int t = spareHotbar(p, ps);
                    if (t < 0) { enter(Status.WYSTAWIAM); return; }
                    click(c, Util.screenSlot(src), t, SlotActionType.SWAP);
                    repairBottleSlot = t;
                }
                step = 1;
                stepStart = now;
            }
            case 1 -> {
                if (now - stepStart < 150) return;
                click(c, Util.screenSlot(ps), 40, SlotActionType.SWAP); // kilof do drugiej ręki
                pickInOffhand = true;
                Util.setSelectedSlot(p, repairBottleSlot);
                step = 2;
                stepStart = now;
            }
            case 2 -> {
                if (now - stepStart < 150) return;
                boolean ok = Aim.rotate(p, p.getYaw(), 90f, cfg.smooth + 0.1);
                if (ok || p.getPitch() > 85) {
                    step = 3;
                    lastThrow = 0;
                    stepStart = now;
                }
            }
            case 3 -> {
                Aim.rotate(p, p.getYaw(), 90f, 0.5);
                ItemStack off = p.getOffHandStack();
                if (off.isEmpty() || off.getDamage() == 0 || now - stepStart > 90_000) {
                    step = 4;
                    stepStart = now;
                    return;
                }
                if (now - lastThrow < 100 + Util.rand(0, 30)) return;
                ItemStack held = p.getInventory().getStack(Util.getSelectedSlot(p));
                if (!held.isOf(Items.EXPERIENCE_BOTTLE)) {
                    int src = -1;
                    for (int i = 0; i < 36; i++) {
                        if (p.getInventory().getStack(i).isOf(Items.EXPERIENCE_BOTTLE)) { src = i; break; }
                    }
                    if (src < 0) { step = 4; stepStart = now; return; }
                    click(c, Util.screenSlot(src), Util.getSelectedSlot(p), SlotActionType.SWAP);
                    lastThrow = now;
                    return;
                }
                c.interactionManager.interactItem(p, Hand.MAIN_HAND);
                p.swingHand(Hand.MAIN_HAND);
                lastThrow = now;
            }
            case 4 -> {
                if (now - stepStart < 200) return;
                restoreRepair(c);
                enter(Status.WYSTAWIAM);
            }
            default -> { }
        }
    }

    /** Oddaje kilof z drugiej ręki na jego slot (także przy zatrzymaniu bota w trakcie naprawy). */
    private void restoreRepair(MinecraftClient c) {
        if (!pickInOffhand || c.player == null || c.interactionManager == null) return;
        pickInOffhand = false;
        click(c, Util.screenSlot(Config.I.pickSlot - 1), 40, SlotActionType.SWAP);
        Util.setSelectedSlot(c.player, Config.I.pickSlot - 1);
    }

    // ===================================================================
    // Wystawianie obsydianu (/wystaw 64 <cena>), maks. 3 przedmioty na rynku
    // ===================================================================
    private int findFullObsidian(ClientPlayerEntity p) {
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (s.isOf(Items.OBSIDIAN) && s.getCount() >= 64) return i;
        }
        return -1;
    }

    private void tickList(MinecraftClient c, long now) {
        ClientPlayerEntity p = c.player;
        Config cfg = Config.I;
        switch (step) {
            case 0 -> {
                if (!cfg.listEnabled || !Util.isOverworld(c.world)) { finishList(c); return; }
                if (cfg.activeListings >= cfg.maxListings) {
                    detail = "Limit rynku " + cfg.activeListings + "/" + cfg.maxListings;
                    finishList(c);
                    return;
                }
                int s = findFullObsidian(p);
                if (s < 0) { finishList(c); return; }
                int target = s;
                if (s >= 9 || s == cfg.pickSlot - 1) {
                    target = spareHotbar(p, cfg.pickSlot - 1);
                    if (target < 0) { lastError = "Brak wolnego slotu na pasku do wystawienia"; finishList(c); return; }
                    click(c, Util.screenSlot(s), target, SlotActionType.SWAP);
                }
                listSlot = target;
                Util.setSelectedSlot(p, target);
                // wyślij do serwera zmianę slotu PRZED komendą
                p.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(target));
                listBefore = Util.count(p, Items.OBSIDIAN);
                step = 1;
                stepStart = now;
            }
            case 1 -> {
                if (now - stepStart < 90) return;
                listMark = now;
                Util.sendCommand(c, "wystaw 64 " + cfg.price);
                step = 2;
                stepStart = now;
            }
            case 2 -> {
                if (now - stepStart < 700) return;
                int after = Util.count(p, Items.OBSIDIAN);
                if (listBefore - after >= 64) {
                    cfg.activeListings = Math.min(cfg.maxListings, cfg.activeListings + 1);
                    cfg.totalListed++;
                    listedSession++;
                    Config.save();
                    step = 0; // kolejny pełny stos
                } else {
                    // NIE ponawiamy; zapisujemy odpowiedź serwera i idziemy dalej
                    String msg = ChatLog.lastSince(listMark);
                    lastError = "Wystawienie nieudane: " + (msg == null ? "brak odpowiedzi serwera" : msg);
                    if (msg != null) {
                        String l = msg.toLowerCase();
                        if (l.contains("limit") || l.contains("maksym") || l.contains("więcej")) {
                            cfg.activeListings = cfg.maxListings;
                        }
                    }
                    finishList(c);
                }
            }
            default -> { }
        }
    }

    private void finishList(MinecraftClient c) {
        if (c.player != null) Util.setSelectedSlot(c.player, Config.I.pickSlot - 1);
        enter(Status.IDE_DO_PORTALU);
    }

    // ===================================================================
    // Overworld: do portalu i przez portal
    // ===================================================================
    private void tickGoPortal(MinecraftClient c, long now) {
        ClientPlayerEntity p = c.player;
        ClientWorld w = c.world;
        if (Util.isNether(w)) { enter(Status.CZEKAM_PO_TELEPORCIE); return; }
        if (now - phaseStart > 60_000) { fail("Za długo idę do portalu"); return; }
        switch (step) {
            case 0 -> {
                if (!ensurePick(c)) { stop("Brak kilofa (diamentowy/netherytowy)"); return; }
                if (inventoryFull(p)) { stop("Pełny ekwipunek"); return; }
                cycleInProgress = true;
                BlockPos pb = PortalUtil.findNearest(w, p.getBlockPos(), Config.I.portalRadius);
                if (pb == null) { fail("Brak portalu w promieniu " + Config.I.portalRadius + " bloków"); return; }
                while (w.getBlockState(pb.down()).isOf(Blocks.NETHER_PORTAL)) pb = pb.down();
                Direction.Axis axis = w.getBlockState(pb).get(net.minecraft.block.NetherPortalBlock.AXIS);
                Direction[] perp = PortalUtil.perpendicular(axis);
                double side = axis == Direction.Axis.X ? p.getZ() - (pb.getZ() + 0.5) : p.getX() - (pb.getX() + 0.5);
                Direction use = side >= 0 ? perp[0] : perp[1];
                portalTarget = new Vec3d(pb.getX() + 0.5, pb.getY(), pb.getZ() + 0.5);
                portalWaypoint = portalTarget.add(use.getOffsetX() * 2.0, 0, use.getOffsetZ() * 2.0);
                mover.begin(portalWaypoint, 0.5);
                step = 1;
            }
            case 1 -> {
                Mover.Result r = mover.tick(c);
                if (r == Mover.Result.ARRIVED) { mover.begin(portalTarget, 0.12); step = 2; }
                else if (r == Mover.Result.HAZARD) fail("Zatrzymano przed lawą/przepaścią");
                else if (r == Mover.Result.STUCK) fail("Utknąłem w drodze do portalu");
            }
            case 2 -> {
                if (w.getBlockState(p.getBlockPos()).isOf(Blocks.NETHER_PORTAL)) {
                    Mover.releaseAll(c);
                    enter(Status.PRZECHODZE_PRZEZ_PORTAL);
                    return;
                }
                Mover.Result r = mover.tick(c);
                if (r == Mover.Result.ARRIVED) {
                    if (w.getBlockState(p.getBlockPos()).isOf(Blocks.NETHER_PORTAL)
                            || w.getBlockState(p.getBlockPos().up()).isOf(Blocks.NETHER_PORTAL)) {
                        enter(Status.PRZECHODZE_PRZEZ_PORTAL);
                    } else {
                        fail("Nie udało się wejść w portal");
                    }
                } else if (r == Mover.Result.HAZARD) fail("Zatrzymano przed lawą/przepaścią");
                else if (r == Mover.Result.STUCK) fail("Utknąłem przy portalu");
            }
            default -> { }
        }
    }

    private void tickInPortal(MinecraftClient c, long now) {
        Mover.releaseAll(c);
        if (Util.isNether(c.world)) { enter(Status.CZEKAM_PO_TELEPORCIE); return; }
        if (now - phaseStart > 30_000) { fail("Teleport przez portal nie nastąpił"); return; }
        // wypchnięty z portalu? wróć
        ClientPlayerEntity p = c.player;
        if (now - phaseStart > 2000 && !c.world.getBlockState(p.getBlockPos()).isOf(Blocks.NETHER_PORTAL)
                && !c.world.getBlockState(p.getBlockPos().up()).isOf(Blocks.NETHER_PORTAL)) {
            enter(Status.IDE_DO_PORTALU);
        }
    }

    // ===================================================================
    // Nether: wyjście z portalu w bok, wyliczenie ramy
    // ===================================================================
    private boolean freeCell(ClientWorld w, BlockPos feet) {
        return !Util.isSolid(w, feet) && !Util.isSolid(w, feet.up())
                && !Util.isLava(w, feet) && !Util.isLava(w, feet.up())
                && !w.getBlockState(feet).isOf(Blocks.FIRE) && !w.getBlockState(feet).isOf(Blocks.SOUL_FIRE);
    }

    private boolean groundOk(ClientWorld w, BlockPos feet) {
        BlockPos g = feet.down();
        return Util.isSolid(w, g) && !Util.isLava(w, g) && !w.getBlockState(g).isOf(Blocks.MAGMA_BLOCK);
    }

    private void tickExitPortal(MinecraftClient c, long now) {
        ClientPlayerEntity p = c.player;
        ClientWorld w = c.world;
        if (step == 0) {
            BlockPos pb = PortalUtil.findNearest(w, p.getBlockPos(), 6);
            if (pb == null) {
                if (now - stepStart > 3000) fail("Nie widzę portalu w Netherze");
                return;
            }
            PortalUtil.Info info = PortalUtil.analyze(w, pb);
            if (info == null) { fail("Nie można odczytać portalu"); return; }
            Direction[] dirs = PortalUtil.perpendicular(info.axis());
            Vec3d best = null;
            int bestScore = -1;
            for (Direction d : dirs) {
                int score = 0;
                boolean ok = true;
                for (double dist : new double[]{1.0, 1.7, 2.4}) {
                    BlockPos feet = BlockPos.ofFloored(p.getX() + d.getOffsetX() * dist, p.getY(), p.getZ() + d.getOffsetZ() * dist);
                    if (!freeCell(w, feet) || !groundOk(w, feet)) { ok = false; break; }
                    score++;
                }
                if (ok) {
                    // lekka preferencja strony, po której już stoimy
                    score += 0;
                    if (score > bestScore) {
                        bestScore = score;
                        best = new Vec3d(p.getX() + d.getOffsetX() * 2.4, p.getY(), p.getZ() + d.getOffsetZ() * 2.4);
                    }
                }
            }
            if (best == null) { fail("Brak miejsca przy wyjściu z portalu"); return; }
            exitTarget = best;
            mover.begin(exitTarget, 0.3);
            step = 1;
            return;
        }
        if (now - phaseStart > 20_000) { fail("Za długo wychodzę z portalu"); return; }
        Mover.Result r = mover.tick(c);
        if (r == Mover.Result.ARRIVED) enter(Status.SZUKAM_PORTALU);
        else if (r == Mover.Result.HAZARD) fail("Zatrzymano przed lawą/przepaścią przy wyjściu");
        else if (r == Mover.Result.STUCK) fail("Utknąłem przy wyjściu z portalu");
    }

    private void tickFindFrame(MinecraftClient c, long now) {
        ClientPlayerEntity p = c.player;
        ClientWorld w = c.world;
        Mover.releaseAll(c);
        BlockPos pb = PortalUtil.findNearest(w, p.getBlockPos(), 10);
        if (pb == null) {
            if (now - phaseStart > 3000) fail("Brak portalu w Netherze");
            return;
        }
        PortalUtil.Info info = PortalUtil.analyze(w, pb);
        if (info == null || info.frame().isEmpty()) { fail("Brak ramy z obsydianu"); return; }
        frame = new ArrayList<>(info.frame());
        frameMinY = info.minY() - 1;
        skipped.clear();
        minedPositions.clear();
        target = null;
        pauseUntil = 0;
        airSince = 0;
        minedThisCycle = 0;
        obsidianBefore = Util.count(p, Items.OBSIDIAN);
        detail = "Rama: " + frame.size() + " bl.";
        enter(Status.KOPIE);
        detail = "Rama: " + frame.size() + " bl.";
    }

    // ===================================================================
    // Kopanie ramy
    // ===================================================================
    private boolean nearLava(ClientWorld w, BlockPos pos) {
        for (Direction d : Direction.values()) if (Util.isLava(w, pos.offset(d))) return true;
        return false;
    }

    /** Czy po wykopaniu bloku zostałaby dziura bez podłoża pod nogami? */
    private boolean leavesHole(ClientWorld w, ClientPlayerEntity p, BlockPos pos) {
        if (pos.getY() > p.getBlockY() - 1) return false;
        double dx = Math.abs(pos.getX() + 0.5 - p.getX()), dz = Math.abs(pos.getZ() + 0.5 - p.getZ());
        if (dx > 1.2 || dz > 1.2) return false;
        return !Util.isSolid(w, pos.down());
    }

    private boolean excluded(ClientWorld w, ClientPlayerEntity p, BlockPos pos) {
        if (skipped.contains(pos)) return true;
        BlockPos under = p.getBlockPos().down();
        if (pos.equals(under)) return true; // blok, na którym stoję
        if (nearLava(w, pos)) return true;
        return leavesHole(w, p, pos);
    }

    private void tickMine(MinecraftClient c, long now) {
        ClientPlayerEntity p = c.player;
        ClientWorld w = c.world;
        if (!ensurePick(c)) { stop("Brak kilofa"); return; }
        ItemStack pick = pickStack(c);
        if (durabilityLeft(pick) <= 10) { stop("Kilof ma ≤10 wytrzymałości"); return; }
        if (now - phaseStart > 10 * 60_000) { fail("Kopanie trwa za długo"); return; }

        if (pauseUntil > now) {
            c.options.attackKey.setPressed(false);
            return; // losowa, ludzka przerwa między blokami
        }

        // aktualny cel
        if (target != null) {
            if (w.getBlockState(target).isAir()) {
                if (airSince == 0) airSince = now;
                else if (now - airSince >= 120) {
                    minedSession++;
                    minedThisCycle++;
                    Config.I.totalMined++;
                    minedPositions.add(target);
                    frame.remove(target);
                    target = null;
                    airSince = 0;
                    pauseUntil = now + Util.rand(0, Config.I.maxPauseMs);
                    detail = "Zostało: " + frame.size();
                }
                return;
            }
            airSince = 0;
            if (!w.getBlockState(target).isOf(Blocks.OBSIDIAN)) { skipped.add(target); target = null; return; }

            Vec3d eye = p.getEyePos();
            if (eye.distanceTo(aimPoint) > 4.3) {
                c.interactionManager.cancelBlockBreaking();
                target = null;
                return;
            }
            if (now >= nextJitter) {
                aimPoint = Aim.jitter(basePoint, target);
                nextJitter = now + Util.rand(180, 480);
            }
            boolean settled = Aim.rotate(p, Aim.yawTo(eye, aimPoint), Aim.pitchTo(eye, aimPoint), Config.I.smooth);
            BlockHitResult hit = Aim.lookingAt(p, target);
            if (hit != null && (settled || Aim.cost(p, aimPoint) < 6)) {
                missTicks = 0;
                if (c.interactionManager.updateBlockBreakingProgress(target, hit.getSide())) {
                    p.swingHand(Hand.MAIN_HAND);
                }
            } else {
                // celownik zjechał z bloku: przerwij kopanie i celuj od nowa
                c.interactionManager.cancelBlockBreaking();
                aimPoint = basePoint.pos();
                nextJitter = now + 300;
                if (++missTicks > 60) { target = null; missTicks = 0; }
            }
            return;
        }

        // wybór nowego celu
        if (frame.isEmpty()) { Mover.releaseAll(c); enter(Status.ZBIERAM); return; }
        BlockPos best = null;
        Aim.Point bestPt = null;
        double bestCost = Double.MAX_VALUE;
        BlockPos nearestFar = null;
        double nearestFarD = Double.MAX_VALUE;
        for (int group = 0; group < 2 && best == null; group++) {
            for (BlockPos pos : frame) {
                boolean bottom = pos.getY() == frameMinY;
                if ((group == 0) == bottom) continue; // grupa 0: górne i boczne, grupa 1: dolny rząd
                if (!w.getBlockState(pos).isOf(Blocks.OBSIDIAN) || excluded(w, p, pos)) continue;
                Aim.Point pt = Aim.bestVisible(c, pos);
                if (pt == null) continue; // zasłonięty
                double dist = p.getEyePos().distanceTo(pt.pos());
                if (dist > 4.2) {
                    if (dist < nearestFarD) { nearestFarD = dist; nearestFar = pos; }
                    continue;
                }
                double cst = Aim.cost(p, pt.pos());
                if (cst < bestCost) { bestCost = cst; best = pos; bestPt = pt; }
            }
        }
        if (best != null) {
            target = best;
            basePoint = bestPt;
            aimPoint = bestPt.pos();
            nextJitter = now + Util.rand(150, 400);
            missTicks = 0;
            approachStart = 0;
            mover.begin(p.getPos(), 0.1);
            Mover.releaseAll(c);
            return;
        }
        // nic w zasięgu: podejdź do najbliższego widocznego lub najbliższego w ogóle
        BlockPos goal = nearestFar;
        if (goal == null) {
            double bd = Double.MAX_VALUE;
            for (BlockPos pos : frame) {
                if (!w.getBlockState(pos).isOf(Blocks.OBSIDIAN) || excluded(w, p, pos)) continue;
                double d = p.getPos().distanceTo(Vec3d.ofCenter(pos));
                if (d < bd) { bd = d; goal = pos; }
            }
        }
        if (goal == null) { Mover.releaseAll(c); enter(Status.ZBIERAM); return; } // reszta niedostępna
        if (approachStart == 0) {
            approachStart = now;
            mover.begin(new Vec3d(goal.getX() + 0.5, p.getY(), goal.getZ() + 0.5), 2.2);
        }
        if (now - approachStart > 8000) {
            skipped.add(goal);
            approachStart = 0;
            Mover.releaseAll(c);
            return;
        }
        Mover.Result r = mover.tick(c);
        if (r == Mover.Result.ARRIVED || r == Mover.Result.HAZARD || r == Mover.Result.STUCK) {
            if (r != Mover.Result.ARRIVED) skipped.add(goal);
            approachStart = 0;
            Mover.releaseAll(c);
            // po dojściu ponów wybór; jeśli dalej nic nie widać, pomiń blok
            if (r == Mover.Result.ARRIVED && Aim.bestVisible(c, goal) == null) skipped.add(goal);
        }
    }

    // ===================================================================
    // Zbieranie dropów
    // ===================================================================
    private ItemEntity nearestObsidian(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        Box box = p.getBoundingBox().expand(24);
        ItemEntity best = null;
        double bd = Double.MAX_VALUE;
        for (ItemEntity e : c.world.getEntitiesByClass(ItemEntity.class, box, ie -> ie.getStack().isOf(Items.OBSIDIAN))) {
            if (badItems.contains(e.getId())) continue;
            double d = e.squaredDistanceTo(p);
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    private void tickCollect(MinecraftClient c, long now) {
        ClientPlayerEntity p = c.player;
        if (step == 0) {
            badItems.clear();
            itemId = -1;
            revisitPass = 0;
            revisit.clear();
            collectIdleSince = now;
            step = 1;
            detail = "";
        }
        if (now - phaseStart < 700) { Mover.releaseAll(c); return; } // niech drop opadnie
        if (inventoryFull(p)) { Mover.releaseAll(c); stop("Pełny ekwipunek"); return; }
        if (now - phaseStart > 120_000) { Mover.releaseAll(c); enter(Status.WPISUJE_HOME); return; }

        // trwa wędrówka do drugiego "miejsca po bloku"
        if (step == 3) {
            if (nearestObsidian(c) != null) { step = 1; return; }
            Mover.Result r = mover.tick(c);
            if (r != Mover.Result.MOVING || now - stepStart > 3500) {
                Mover.releaseAll(c);
                step = 1;
            }
            return;
        }

        ItemEntity it = nearestObsidian(c);
        if (it != null) {
            if (itemId != it.getId()) { itemId = it.getId(); itemStart = now; mover.begin(it.getPos(), 0.45); }
            else mover.begin(it.getPos(), 0.45);
            Mover.Result r = mover.tick(c);
            if (now - itemStart > 7000 || r == Mover.Result.HAZARD || r == Mover.Result.STUCK) {
                badItems.add(it.getId()); // nie da się dojść
                itemId = -1;
                Mover.releaseAll(c);
            }
            collectIdleSince = now;
            return;
        }
        Mover.releaseAll(c);
        if (now - collectIdleSince < 600) return;

        // porównanie przyrostu obsydianu z liczbą wykopanych bloków
        int expected = obsidianBefore + minedThisCycle;
        int actual = Util.count(p, Items.OBSIDIAN);
        if (actual < expected && revisitPass < 2) {
            if (revisit.isEmpty()) {
                revisitPass++;
                Set<Long> cols = new HashSet<>();
                for (BlockPos m : minedPositions) {
                    if (cols.add(((long) m.getX() << 32) ^ (m.getZ() & 0xffffffffL))) revisit.add(m);
                }
                detail = "Brakuje " + (expected - actual) + ", przejście " + revisitPass + "/2";
            }
            BlockPos nxt = revisit.poll();
            if (nxt != null) {
                mover.begin(new Vec3d(nxt.getX() + 0.5, p.getY(), nxt.getZ() + 0.5), 0.9);
                stepStart = now;
                step = 3;
                collectIdleSince = now;
                return;
            }
            collectIdleSince = now;
            return;
        }
        enter(Status.WPISUJE_HOME);
    }

    // ===================================================================
    // /home -> GUI "Twoje domki" -> teleport
    // ===================================================================
    private void tickHomeCmd(MinecraftClient c, long now) {
        Mover.releaseAll(c);
        if (step == 0) {
            Util.sendCommand(c, Config.I.homeCommand);
            step = 1;
            stepStart = now;
            return;
        }
        if (c.currentScreen instanceof GenericContainerScreen) {
            enter(Status.WYBIERAM_HOME);
        } else if (now - stepStart > 6000) {
            fail("GUI home nie otworzyło się");
        }
    }

    private void tickHomeGui(MinecraftClient c, long now) {
        if (!(c.currentScreen instanceof GenericContainerScreen gs)) {
            if (now - phaseStart > 2000) fail("GUI home zniknęło");
            return;
        }
        if (now - phaseStart < 350) return;
        GenericContainerScreenHandler h = gs.getScreenHandler();
        int slot = Config.I.bedSlot;
        int size = h.getRows() * 9;
        if (slot >= size) { stop("Zły numer slotu home (" + slot + " poza GUI)"); return; }
        ItemStack st = h.getSlot(slot).getStack();
        if (st.isEmpty() && now - phaseStart < 2000) return; // zawartość jeszcze nie dotarła
        if (!Util.isBed(st)) { stop("Zły numer slotu home (slot " + slot + " nie jest łóżkiem)"); return; }
        tpDim = c.world.getRegistryKey();
        tpWorld = c.world;
        tpPos = c.player.getPos();
        c.interactionManager.clickSlot(h.syncId, slot, 0, SlotActionType.PICKUP, c.player);
        enter(Status.CZEKAM_NA_TELEPORT);
    }

    private void tickWaitTp(MinecraftClient c, long now) {
        Mover.releaseAll(c);
        if (c.currentScreen instanceof GenericContainerScreen && now - phaseStart > 1500) {
            c.player.closeHandledScreen();
        }
        boolean changed = c.world.getRegistryKey() != tpDim || c.world != tpWorld;
        double moved = Math.hypot(c.player.getX() - tpPos.x, c.player.getZ() - tpPos.z);
        if (changed || moved > 5) {
            tpAttempts = 0;
            enter(Status.CZEKAM_PO_TELEPORCIE);
            return;
        }
        if (now - phaseStart > Config.I.tpTimeoutS * 1000L) {
            tpAttempts++;
            if (tpAttempts >= 3) {
                tpAttempts = 0;
                if (Util.isOverworld(c.world)) {
                    enter(Status.CZEKAM_PO_TELEPORCIE); // już jesteśmy na home
                } else {
                    fail("Teleport po /home nie nastąpił");
                }
            } else {
                if (c.currentScreen != null) c.player.closeHandledScreen();
                enter(Status.WPISUJE_HOME);
            }
        }
    }
}
