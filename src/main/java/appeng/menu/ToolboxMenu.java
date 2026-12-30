package appeng.menu;

import java.util.Objects;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import appeng.api.implementations.menuobjects.ItemMenuHost;
import appeng.api.inventories.InternalInventory;
import appeng.items.contents.NetworkToolMenuHost;
import appeng.items.contents.PatternBoxMenuHost;
import appeng.items.tools.NetworkToolItem;
import appeng.items.tools.PatternBoxItem;
import appeng.menu.slot.RestrictedInputSlot;

/**
 * Helper class for dealing with a network tool or pattern box in the player inventory.
 */
public class ToolboxMenu {
    private final AEBaseMenu menu;
    private final int slot;
    @Nullable
    private final ItemMenuHost host;

    public ToolboxMenu(AEBaseMenu menu) {
        this(menu, NetworkToolItem.findNetworkToolInv(menu.getPlayer()), NetworkToolMenuHost::getInventory,
                RestrictedInputSlot.PlacableItemType.UPGRADES, SlotSemantics.TOOLBOX);
    }

    /**
     * Must be called before the player inventory slots are created, since it locks the slot containing the toolbox
     */
    private <T extends ItemMenuHost> ToolboxMenu(AEBaseMenu menu, @Nullable T host,
            Function<T, InternalInventory> inventoryGetter, RestrictedInputSlot.PlacableItemType slotType,
            SlotSemantic semantic) {
        this.menu = menu;
        this.host = host;

        if (host == null) {
            this.slot = 0;
            return;
        }

        this.slot = Objects.requireNonNullElse(host.getSlot(), 0);
        menu.lockPlayerInventorySlot(this.slot);

        var inventory = inventoryGetter.apply(host);
        for (int i = 0; i < inventory.size(); i++) {
            menu.addSlot(new RestrictedInputSlot(slotType, inventory, i), semantic);
        }
    }

    public static ToolboxMenu patternBox(AEBaseMenu menu) {
        return new ToolboxMenu(menu, PatternBoxItem.findPatternBox(menu.getPlayer()), PatternBoxMenuHost::getInventory,
                RestrictedInputSlot.PlacableItemType.ENCODED_PATTERN, SlotSemantics.PATTERN_BOX);
    }

    public boolean isPresent() {
        return this.host != null;
    }

    public void tick() {
        if (isPresent()) {
            var currentItem = menu.getPlayerInventory().getItem(slot);

            if (currentItem != host.getItemStack()) {
                if (!currentItem.isEmpty()) {
                    if (ItemStack.isSameItem(host.getItemStack(), currentItem)) {
                        menu.getPlayerInventory().setItem(slot, host.getItemStack());
                    } else {
                        menu.setValidMenu(false);
                    }
                } else {
                    menu.setValidMenu(false);
                }
            }
        }
    }

    public Component getName() {
        return this.host != null ? this.host.getItemStack().getHoverName() : Component.empty();
    }

}
