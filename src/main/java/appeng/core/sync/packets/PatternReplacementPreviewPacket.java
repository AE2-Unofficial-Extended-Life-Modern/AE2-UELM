package appeng.core.sync.packets;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.Unpooled;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Player;

import appeng.core.sync.BasePacket;
import appeng.crafting.pattern.PatternReplacer;
import appeng.menu.implementations.PatternReplacementMenu;

public class PatternReplacementPreviewPacket extends BasePacket {
    private static final int MAX_ROW_BYTES = 512 * 1024;

    private final List<PatternReplacer.Row> rows;

    public PatternReplacementPreviewPacket(FriendlyByteBuf data) {
        int size = data.readVarInt();
        this.rows = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            var before = data.readItem();
            var after = data.readBoolean() ? data.readItem() : null;
            var skip = data.readBoolean() ? data.readEnum(PatternReplacer.Skip.class) : null;
            this.rows.add(new PatternReplacer.Row(before, after, skip));
        }
    }

    public PatternReplacementPreviewPacket(List<PatternReplacer.Row> rows) {
        var rowData = new FriendlyByteBuf(Unpooled.buffer());
        int written = 0;
        for (var row : rows) {
            if (rowData.writerIndex() > MAX_ROW_BYTES) {
                break;
            }
            rowData.writeItem(row.before());
            rowData.writeBoolean(row.after() != null);
            if (row.after() != null) {
                rowData.writeItem(row.after());
            }
            rowData.writeBoolean(row.skip() != null);
            if (row.skip() != null) {
                rowData.writeEnum(row.skip());
            }
            written++;
        }
        this.rows = rows.subList(0, written);

        var data = new FriendlyByteBuf(Unpooled.buffer());
        data.writeInt(getPacketID());
        data.writeVarInt(written);
        data.writeBytes(rowData);
        configureWrite(data);
    }

    @Override
    public void clientPacketData(Player player) {
        if (player.containerMenu instanceof PatternReplacementMenu menu) {
            menu.setPreviewRows(rows);
        }
    }
}
