package appeng.items.contents;

import net.minecraft.world.entity.player.Player;

import appeng.api.implementations.menuobjects.ItemMenuHost;
import appeng.api.inventories.InternalInventory;
import appeng.items.tools.PatternBoxItem;
import appeng.menu.locator.ItemMenuHostLocator;
import appeng.util.inv.SupplierInternalInventory;

public class PatternBoxMenuHost extends ItemMenuHost<PatternBoxItem> {
    private final SupplierInternalInventory<InternalInventory> inventory;

    public PatternBoxMenuHost(PatternBoxItem item, Player player, ItemMenuHostLocator locator) {
        super(item, player, locator);
        this.inventory = new SupplierInternalInventory<>(
                new StackDependentSupplier<>(this::getItemStack, PatternBoxItem::getInventory));
    }

    public InternalInventory getInventory() {
        return this.inventory;
    }
}
