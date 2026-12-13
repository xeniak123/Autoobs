package pl.autoobsidian;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.Random;

/** Obrót głowy i celowanie w bloki (płynne, z szumem; raycast sprawdza trafienie). */
public final class Aim {
    private Aim() {}

    /** Punkt na ścianie bloku + ściana. */
    public record Point(Vec3d pos, Direction face) {}

    private static final Random R = new Random();

    public static float yawTo(Vec3d from, Vec3d to) {
        double dx = to.x - from.x, dz = to.z - from.z;
        return (float) MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
    }

    public static float pitchTo(Vec3d from, Vec3d to) {
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        return (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    /** Sumaryczny kąt, o jaki trzeba obrócić głowę, by patrzeć na punkt. */
    public static double cost(ClientPlayerEntity p, Vec3d pt) {
        Vec3d eye = p.getEyePos();
        return Math.abs(MathHelper.wrapDegrees(yawTo(eye, pt) - p.getYaw()))
                + Math.abs(pitchTo(eye, pt) - p.getPitch());
    }

    /**
     * Jeden krok płynnego obrotu w stronę (yawT, pitchT).
     * @return true, gdy głowa jest już praktycznie w celu
     */
    public static boolean rotate(ClientPlayerEntity p, float yawT, float pitchT, double smooth) {
        float yaw = p.getYaw(), pitch = p.getPitch();
        float dy = MathHelper.wrapDegrees(yawT - yaw);
        float dp = pitchT - pitch;
        double f = Math.max(0.05, Math.min(0.9, smooth)) * (0.85 + R.nextDouble() * 0.3);
        float sy = (float) (dy * f), sp = (float) (dp * f);
        float max = 18f;
        sy = MathHelper.clamp(sy, -max, max);
        sp = MathHelper.clamp(sp, -max, max);
        if (Math.abs(dy) < 0.15f) sy = dy;
        if (Math.abs(dp) < 0.15f) sp = dp;
        p.setYaw(yaw + sy);
        p.setPitch(MathHelper.clamp(pitch + sp, -90f, 90f));
        return Math.abs(dy) < 1.5f && Math.abs(dp) < 1.5f;
    }

    public static void rotateTo(ClientPlayerEntity p, Vec3d pt, double smooth) {
        Vec3d eye = p.getEyePos();
        rotate(p, yawTo(eye, pt), pitchTo(eye, pt), smooth);
    }

    private static final double[][] OFFS = {
            {0, 0}, {0.22, 0.22}, {-0.22, 0.22}, {0.22, -0.22}, {-0.22, -0.22}, {0.3, 0}, {-0.3, 0}, {0, 0.3}, {0, -0.3}
    };

    /**
     * Najlepszy widoczny punkt na ścianie bloku (środek ściany bez sąsiada, do której
     * promień z oczu trafia dokładnie w ten blok). Zwraca null, gdy blok jest zasłonięty.
     */
    public static Point bestVisible(MinecraftClient c, BlockPos pos) {
        ClientPlayerEntity p = c.player;
        ClientWorld w = c.world;
        if (p == null || w == null) return null;
        Vec3d eye = p.getEyePos();
        Vec3d center = Vec3d.ofCenter(pos);
        Point best = null;
        double bestCost = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            BlockPos nb = pos.offset(d);
            if (!w.getBlockState(nb).getCollisionShape(w, nb).isEmpty()) continue; // ściana przysłonięta
            Vec3d n = new Vec3d(d.getOffsetX(), d.getOffsetY(), d.getOffsetZ());
            if (eye.subtract(center).dotProduct(n) <= 0.5) continue; // ściana odwrócona od oczu
            Vec3d faceCenter = center.add(n.multiply(0.5));
            for (double[] o : OFFS) {
                Vec3d pt = withTangent(faceCenter, d, o[0], o[1]);
                if (hitsBlock(w, p, eye, pt.subtract(n.multiply(0.02)), pos)) {
                    double cst = cost(p, pt) + (o[0] == 0 && o[1] == 0 ? 0 : 3);
                    if (cst < bestCost) {
                        bestCost = cst;
                        best = new Point(pt, d);
                    }
                    break; // dla tej ściany wystarczy pierwszy widoczny punkt
                }
            }
        }
        return best;
    }

    private static Vec3d withTangent(Vec3d base, Direction face, double u, double v) {
        return switch (face.getAxis()) {
            case X -> base.add(0, u, v);
            case Y -> base.add(u, 0, v);
            case Z -> base.add(u, v, 0);
        };
    }

    private static boolean hitsBlock(ClientWorld w, ClientPlayerEntity p, Vec3d from, Vec3d to, BlockPos pos) {
        BlockHitResult r = w.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, p));
        return r.getType() == HitResult.Type.BLOCK && r.getBlockPos().equals(pos);
    }

    /** Losowe mikro-przesunięcie punktu celowania po ścianie (mikro ruchy ręki). */
    public static Vec3d jitter(Point base, BlockPos pos) {
        double amp = 0.15;
        double u = (R.nextDouble() * 2 - 1) * amp, v = (R.nextDouble() * 2 - 1) * amp;
        Vec3d pt = withTangent(base.pos(), base.face(), u, v);
        double x = pt.x, y = pt.y, z = pt.z;
        Direction.Axis a = base.face().getAxis();
        if (a != Direction.Axis.X) x = MathHelper.clamp(x, pos.getX() + 0.12, pos.getX() + 0.88);
        if (a != Direction.Axis.Y) y = MathHelper.clamp(y, pos.getY() + 0.12, pos.getY() + 0.88);
        if (a != Direction.Axis.Z) z = MathHelper.clamp(z, pos.getZ() + 0.12, pos.getZ() + 0.88);
        return new Vec3d(x, y, z);
    }

    /** Raycast z aktualnego obrotu głowy: czy celownik jest na danym bloku? */
    public static BlockHitResult lookingAt(ClientPlayerEntity p, BlockPos pos) {
        HitResult h = p.raycast(5.0, 1.0f, false);
        if (h instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK && b.getBlockPos().equals(pos)) {
            return b;
        }
        return null;
    }
}
