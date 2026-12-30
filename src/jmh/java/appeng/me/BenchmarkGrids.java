package appeng.me;

import java.util.Set;

import org.jetbrains.annotations.Nullable;

import net.minecraft.server.level.ServerLevel;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IGridNodeService;
import appeng.api.networking.energy.IAEPowerStorage;

/**
 * Builds grids out of bare {@link GridNode grid nodes} for benchmarks, without placing any blocks in a level. This is
 * the same approach the unit tests take (see {@code AbstractGridNodeTest}).
 * <p>
 * Grids register themselves with the tick handler, which only allows that on the server thread, so these methods must
 * be called on a thread of the server thread group. No server is running, so the benchmarks are in full control of when
 * the grids tick.
 */
public final class BenchmarkGrids {
    private static final IGridNodeListener<Object> LISTENER = (owner, node) -> {
    };

    private BenchmarkGrids() {
    }

    /**
     * Creates a node that has joined a grid of its own, and offers the given service.
     */
    public static <T extends IGridNodeService> GridNode createNode(ServerLevel level, @Nullable Class<T> serviceClass,
            @Nullable T service) {
        var node = new GridNode(level, new Object(), LISTENER, Set.of());
        if (serviceClass != null) {
            node.addService(serviceClass, service);
        }
        node.markReady();
        return node;
    }

    public static GridNode createNode(ServerLevel level) {
        return createNode(level, null, null);
    }

    /**
     * Creates a node that powers its grid with an unlimited amount of energy.
     */
    public static GridNode createPowerNode(ServerLevel level) {
        return createNode(level, IAEPowerStorage.class, new InfinitePowerStorage());
    }

    /**
     * Connects the two nodes, merging their grids.
     */
    public static void connect(IGridNode a, IGridNode b) {
        GridHelper.createConnection(a, b);
    }

    /**
     * Runs a full tick of all services of the grid, like the tick handler does once per server tick.
     */
    public static void tick(IGrid grid, ServerLevel level) {
        var internalGrid = (Grid) grid;
        internalGrid.onServerStartTick();
        internalGrid.onLevelStartTick(level);
        internalGrid.onLevelEndTick(level);
        internalGrid.onServerEndTick();
    }
}
