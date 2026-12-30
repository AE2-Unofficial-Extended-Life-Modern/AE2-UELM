package appeng.api.movable;

import java.util.Collections;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Event;

/**
 * Posted after spatial has swapped two regions, once for each region.
 */
public class SpatialSwapEvent extends Event {
    private final ServerLevel level;
    private final List<BlockPos> changedPositions;

    public SpatialSwapEvent(ServerLevel level, List<BlockPos> changedPositions) {
        this.level = level;
        this.changedPositions = Collections.unmodifiableList(changedPositions);
    }

    public ServerLevel getLevel() {
        return level;
    }

    /**
     * @return The positions in the level that were changed, may have duplicates.
     */
    public List<BlockPos> getChangedPositions() {
        return changedPositions;
    }
}
