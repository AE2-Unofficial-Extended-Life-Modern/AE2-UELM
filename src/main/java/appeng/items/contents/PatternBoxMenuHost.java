package appeng.items.contents;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.implementations.menuobjects.ItemMenuHost;
import appeng.api.inventories.InternalInventory;
import appeng.util.inv.AppEngInternalInventory;
import appeng.util.inv.InternalInventoryHost;
import appeng.util.inv.filter.IAEItemFilter;

public class PatternBoxMenuHost extends ItemMenuHost implements InternalInventoryHost {
    public static final int SLOTS = 27;

    private final AppEngInternalInventory inventory;

    public PatternBoxMenuHost(@Nullable Player player, @Nullable Integer slot, ItemStack itemStack) {
        super(player, slot, itemStack);
        this.inventory = new AppEngInternalInventory(this, SLOTS);
        this.inventory.setEnableClientEvents(true);
        this.inventory.setFilter(new EncodedPatternFilter());
        if (itemStack.hasTag()) {
            this.inventory.readFromNBT(itemStack.getTag(), "inv");
        }
    }

    @Override
    public boolean onBroadcastChanges(AbstractContainerMenu menu) {
        return ensureItemStillInSlot();
    }

    @Override
    public void saveChanges() {
        this.inventory.writeToNBT(getItemStack().getOrCreateTag(), "inv");
    }

    @Override
    public void onChangeInventory(InternalInventory inv, int slot) {
    }

    public InternalInventory getInventory() {
        return this.inventory;
    }

    private static class EncodedPatternFilter implements IAEItemFilter {
        @Override
        public boolean allowInsert(InternalInventory inv, int slot, ItemStack stack) {
            return PatternDetailsHelper.isEncodedPattern(stack);
        }
    }
}
