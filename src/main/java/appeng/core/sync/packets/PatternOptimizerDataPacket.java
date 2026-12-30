package appeng.core.sync.packets;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.Unpooled;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Player;

import appeng.core.sync.BasePacket;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.crafting.PatternOptimizerEntry;

public class PatternOptimizerDataPacket extends BasePacket {
    private final List<PatternOptimizerEntry> entries;

    public PatternOptimizerDataPacket(FriendlyByteBuf data) {
        int size = data.readVarInt();
        this.entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            this.entries.add(PatternOptimizerEntry.read(data));
        }
    }

    public PatternOptimizerDataPacket(List<PatternOptimizerEntry> entries) {
        this.entries = entries;

        var data = new FriendlyByteBuf(Unpooled.buffer());
        data.writeInt(getPacketID());
        data.writeVarInt(entries.size());
        for (var entry : entries) {
            entry.write(data);
        }
        configureWrite(data);
    }

    @Override
    public void clientPacketData(Player player) {
        if (player.containerMenu instanceof CraftConfirmMenu menu) {
            menu.setPatternOptimizerEntries(entries);
        }
    }
}
