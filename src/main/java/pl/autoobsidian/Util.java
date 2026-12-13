package pl.autoobsidian;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Drobne funkcje pomocnicze. */
public final class Util {
    private Util() {}

    public static long now() {
        return System.currentTimeMillis();
    }

    public static boolean isNether(ClientWorld w) {
        return w != null && w.getRegistryKey() == World.NETHER;
    }

    public static boolean isOverworld(ClientWorld w) {
        return w != null && w.getRegistryKey() == World.OVERWORLD;
    }

    /** Wysyła komendę (z lub bez początkowego "/"). */
    public static void sendCommand(MinecraftClient c, String cmd) {
        if (c.getNetworkHandler() == null) return;
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        c.getNetworkHandler().sendChatCommand(cmd);
    }

    // Jedno miejsce dostępu do wybranego slotu (w razie zmiany API wystarczy poprawić tutaj).
    public static int getSelectedSlot(ClientPlayerEntity p) {
        return p.getInventory().selectedSlot;
    }

    public static void setSelectedSlot(ClientPlayerEntity p, int slot) {
        p.getInventory().selectedSlot = slot;
    }

    /** Indeks slotu ekwipunku gracza (0-35) -> numer slotu w PlayerScreenHandler. */
    public static int screenSlot(int invIndex) {
        return invIndex < 9 ? 36 + invIndex : invIndex;
    }

    public static int count(ClientPlayerEntity p, Item item) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (s.isOf(item)) n += s.getCount();
        }
        return n;
    }

    public static boolean isSolid(ClientWorld w, BlockPos pos) {
        return !w.getBlockState(pos).getCollisionShape(w, pos).isEmpty();
    }

    public static boolean isLava(ClientWorld w, BlockPos pos) {
        return w.getFluidState(pos).isIn(FluidTags.LAVA);
    }

    public static boolean isBed(ItemStack s) {
        return !s.isEmpty() && Registries.ITEM.getId(s.getItem()).getPath().endsWith("_bed");
    }

    public static int rand(int lo, int hi) {
        if (hi <= lo) return lo;
        return lo + (int) (Math.random() * (hi - lo + 1));
    }
}
