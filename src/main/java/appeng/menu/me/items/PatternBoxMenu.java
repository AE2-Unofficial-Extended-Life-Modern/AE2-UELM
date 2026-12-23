package appeng.menu.me.items;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;

import appeng.items.contents.PatternBoxMenuHost;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.implementations.MenuTypeBuilder;
import appeng.menu.slot.RestrictedInputSlot;

/**
 * @see appeng.client.gui.me.items.PatternBoxScreen
 */
public class PatternBoxMenu extends AEBaseMenu {
    public static final MenuType<PatternBoxMenu> TYPE = MenuTypeBuilder
            .create(PatternBoxMenu::new, PatternBoxMenuHost.class)
            .build("pattern_box");

    public PatternBoxMenu(int id, Inventory playerInventory, PatternBoxMenuHost host) {
        super(TYPE, id, playerInventory, host);

        var inventory = host.getInventory();
        for (int i = 0; i < inventory.size(); i++) {
            this.addSlot(new RestrictedInputSlot(RestrictedInputSlot.PlacableItemType.ENCODED_PATTERN, inventory, i),
                    SlotSemantics.ENCODED_PATTERN);
        }

        this.createPlayerInventorySlots(playerInventory);
    }
}
