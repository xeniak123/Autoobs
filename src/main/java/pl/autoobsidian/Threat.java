package pl.autoobsidian;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;

/** Wykrywanie obrażeń od ghasta / piglinów i ucieczka z serwera. */
public final class Threat {
    private Threat() {}

    private static float lastHp = -1;

    public static void reset() {
        lastHp = -1;
    }

    /** @return true, jeśli bot właśnie opuścił serwer. */
    public static boolean check(MinecraftClient c, Bot bot) {
        if (c.player == null || c.world == null) return false;
        float hp = c.player.getHealth();
        float prev = lastHp;
        lastHp = hp;
        if (!Config.I.fleeEnabled || prev < 0 || hp >= prev - 0.001f) return false;
        String src = detect(c);
        if (src == null) return false;
        bot.leaveServer(c, "Obrażenia od " + src + " – wychodzę z serwera");
        return true;
    }

    /**
     * Klient nie zna źródła obrażeń wprost, więc sprawdzamy, czy w pobliżu jest ghast
     * (lub jego kula ognia) albo piglin w zasięgu ataku.
     */
    private static String detect(MinecraftClient c) {
        for (Entity e : c.world.getEntities()) {
            if (e == c.player) continue;
            double d = e.squaredDistanceTo(c.player);
            EntityType<?> t = e.getType();
            if (t == EntityType.GHAST && d < 60 * 60) return "ghasta";
            if (t == EntityType.FIREBALL && d < 14 * 14) return "ghasta";
            if ((t == EntityType.PIGLIN || t == EntityType.PIGLIN_BRUTE || t == EntityType.ZOMBIFIED_PIGLIN) && d < 7 * 7) {
                return "piglina";
            }
        }
        return null;
    }
}
