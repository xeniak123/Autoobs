package pl.autoobsidian;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Random;

/** Chodzenie prosto do celu: skręcanie głowy, skok przy przeszkodzie, omijanie utknięć, stop przed lawą/przepaścią. */
public final class Mover {
    public enum Result { MOVING, ARRIVED, HAZARD, STUCK }

    private static final Random R = new Random();

    private Vec3d target;
    private double stop;
    private Vec3d lastPos;
    private int tick, strikes, strafeTicks, strafeDir;

    public void begin(Vec3d target, double stopDist) {
        this.target = target;
        this.stop = stopDist;
        this.lastPos = null;
        this.tick = 0;
        this.strikes = 0;
        this.strafeTicks = 0;
    }

    public Result tick(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        ClientWorld w = c.world;
        if (p == null || w == null || target == null) return Result.MOVING;
        double dx = target.x - p.getX(), dz = target.z - p.getZ();
        double hd = Math.hypot(dx, dz);
        if (hd <= stop) {
            releaseAll(c);
            return Result.ARRIVED;
        }
        float yawT = (float) MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        Aim.rotate(p, yawT, 10f, Config.I.smooth + 0.1);
        float diff = Math.abs(MathHelper.wrapDegrees(yawT - p.getYaw()));

        if (hazardAhead(w, p, dx / hd, dz / hd)) {
            releaseAll(c);
            return Result.HAZARD;
        }

        boolean forward = diff < 45;
        // wykrywanie utknięcia co 10 ticków
        tick++;
        if (tick % 10 == 0) {
            Vec3d pos = p.getPos();
            if (lastPos != null) {
                double moved = pos.distanceTo(lastPos);
                if (moved < 0.06) {
                    strikes++;
                    strafeTicks = 8;
                    strafeDir = R.nextBoolean() ? 1 : -1;
                } else if (moved > 0.3) {
                    strikes = 0;
                }
            }
            lastPos = pos;
            if (strikes >= 7) {
                releaseAll(c);
                return Result.STUCK;
            }
        }

        boolean jump = p.isOnGround() && (p.horizontalCollision
                || (target.y > p.getY() + 0.6 && hd < 3.0)
                || (strafeTicks > 0 && strafeTicks == 8));
        boolean left = false, right = false;
        if (strafeTicks > 0) {
            strafeTicks--;
            if (strafeDir > 0) right = true; else left = true;
        }
        c.options.forwardKey.setPressed(forward);
        c.options.backKey.setPressed(false);
        c.options.leftKey.setPressed(left);
        c.options.rightKey.setPressed(right);
        c.options.jumpKey.setPressed(jump);
        c.options.sprintKey.setPressed(Config.I.sprint && forward && strafeTicks == 0);
        return Result.MOVING;
    }

    /** Czy krok naprzód skończy się lawą lub głębokim spadkiem? */
    private static boolean hazardAhead(ClientWorld w, ClientPlayerEntity p, double ux, double uz) {
        int fy = p.getBlockY();
        for (double d : new double[]{0.8, 1.5}) {
            BlockPos bp = BlockPos.ofFloored(p.getX() + ux * d, fy, p.getZ() + uz * d);
            for (int k = -1; k <= 3; k++) {
                if (Util.isLava(w, bp.down(Math.max(k, 0)).up(k < 0 ? 1 : 0))) return true;
            }
            if (Util.isSolid(w, bp) && Util.isSolid(w, bp.up())) continue; // ściana, nie przepaść
            boolean ground = false;
            for (int k = 1; k <= 3; k++) {
                if (Util.isSolid(w, bp.down(k))) { ground = true; break; }
            }
            if (!ground && !Util.isSolid(w, bp)) return true;
        }
        return false;
    }

    /** Zwalnia klawisze ruchu i ataku. */
    public static void releaseAll(MinecraftClient c) {
        if (c.options == null) return;
        c.options.forwardKey.setPressed(false);
        c.options.backKey.setPressed(false);
        c.options.leftKey.setPressed(false);
        c.options.rightKey.setPressed(false);
        c.options.jumpKey.setPressed(false);
        c.options.sprintKey.setPressed(false);
        c.options.sneakKey.setPressed(false);
        c.options.attackKey.setPressed(false);
        c.options.useKey.setPressed(false);
    }
}
