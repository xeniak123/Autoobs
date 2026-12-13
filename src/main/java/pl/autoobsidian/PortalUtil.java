package pl.autoobsidian;

import net.minecraft.block.Blocks;
import net.minecraft.block.NetherPortalBlock;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.*;

/** Szukanie portali, flood fill i wyliczanie ramy z obsydianu. */
public final class PortalUtil {
    private PortalUtil() {}

    public record Info(Direction.Axis axis, Set<BlockPos> portal, int minY, int maxY, List<BlockPos> frame) {}

    /** Najbliższy (poziomo) blok portalu w promieniu r, albo null. */
    public static BlockPos findNearest(ClientWorld w, BlockPos center, int r) {
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                for (int y = -8; y <= 8; y++) {
                    m.set(center.getX() + x, center.getY() + y, center.getZ() + z);
                    if (w.getBlockState(m).isOf(Blocks.NETHER_PORTAL)) {
                        double d = x * x + z * z + y * y * 0.5;
                        if (d < bd) {
                            bd = d;
                            best = m.toImmutable();
                        }
                    }
                }
            }
        }
        return best;
    }

    /** Flood fill po blokach portalu i wyliczenie CAŁEJ ramy (z rogami), jeszcze przed zniszczeniem portalu. */
    public static Info analyze(ClientWorld w, BlockPos start) {
        if (!w.getBlockState(start).isOf(Blocks.NETHER_PORTAL)) return null;
        Direction.Axis axis = w.getBlockState(start).get(NetherPortalBlock.AXIS);
        Direction along = axis == Direction.Axis.X ? Direction.EAST : Direction.SOUTH;
        Set<BlockPos> seen = new HashSet<>();
        Deque<BlockPos> q = new ArrayDeque<>();
        q.add(start);
        seen.add(start);
        while (!q.isEmpty() && seen.size() < 400) {
            BlockPos p = q.poll();
            for (Direction d : new Direction[]{along, along.getOpposite(), Direction.UP, Direction.DOWN}) {
                BlockPos n = p.offset(d);
                if (!seen.contains(n) && w.getBlockState(n).isOf(Blocks.NETHER_PORTAL)
                        && w.getBlockState(n).get(NetherPortalBlock.AXIS) == axis) {
                    seen.add(n);
                    q.add(n);
                }
            }
        }
        int minA = Integer.MAX_VALUE, maxA = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (BlockPos p : seen) {
            int a = axis == Direction.Axis.X ? p.getX() : p.getZ();
            minA = Math.min(minA, a);
            maxA = Math.max(maxA, a);
            minY = Math.min(minY, p.getY());
            maxY = Math.max(maxY, p.getY());
        }
        int fixed = axis == Direction.Axis.X ? start.getZ() : start.getX();
        List<BlockPos> frame = new ArrayList<>();
        for (int a = minA - 1; a <= maxA + 1; a++) {
            for (int y = minY - 1; y <= maxY + 1; y++) {
                boolean interior = a >= minA && a <= maxA && y >= minY && y <= maxY;
                if (interior) continue;
                BlockPos pos = axis == Direction.Axis.X ? new BlockPos(a, y, fixed) : new BlockPos(fixed, y, a);
                if (w.getBlockState(pos).isOf(Blocks.OBSIDIAN)) frame.add(pos);
            }
        }
        return new Info(axis, seen, minY, maxY, frame);
    }

    /** Dwa kierunki prostopadłe do płaszczyzny portalu. */
    public static Direction[] perpendicular(Direction.Axis portalAxis) {
        return portalAxis == Direction.Axis.X
                ? new Direction[]{Direction.SOUTH, Direction.NORTH}
                : new Direction[]{Direction.EAST, Direction.WEST};
    }
}
