package appeng.items.tools;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.implementations.menuobjects.IMenuItem;
import appeng.api.inventories.InternalInventory;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.items.AEBaseItem;
import appeng.items.contents.PatternBoxMenuHost;
import appeng.items.storage.StorageCellTooltipComponent;
import appeng.menu.MenuOpener;
import appeng.menu.locator.ItemMenuHostLocator;
import appeng.menu.locator.MenuLocators;
import appeng.menu.me.items.PatternBoxMenu;
import appeng.util.inv.AppEngInternalInventory;
import appeng.util.inv.InternalInventoryHost;
import appeng.util.inv.filter.IAEItemFilter;

public class PatternBoxItem extends AEBaseItem implements IMenuItem {
    private static final int SLOTS = 27;

    public PatternBoxItem(Properties properties) {
        super(properties);
    }

    @Override
    public PatternBoxMenuHost getMenuHost(Player player, ItemMenuHostLocator locator,
            @Nullable BlockHitResult hitResult) {
        return new PatternBoxMenuHost(this, player, locator);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide()) {
            MenuOpener.open(PatternBoxMenu.TYPE, player, MenuLocators.forHand(player, hand));
        }

        return new InteractionResultHolder<>(InteractionResult.sidedSuccess(level.isClientSide()),
                player.getItemInHand(hand));
    }

    @Nullable
    public static PatternBoxMenuHost findPatternBox(Player player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).getItem() instanceof PatternBoxItem patternBox) {
                return patternBox.getMenuHost(player, MenuLocators.forInventorySlot(i), null);
            }
        }
        return null;
    }

    @Override
    public Optional<TooltipComponent> getTooltipImage(ItemStack stack) {
        var patterns = new LinkedHashMap<AEItemKey, Integer>();
        for (var pattern : getInventory(stack)) {
            patterns.merge(AEItemKey.of(pattern), pattern.getCount(), Integer::sum);
        }
        if (patterns.isEmpty()) {
            return Optional.empty();
        }

        var stacks = new ArrayList<GenericStack>(patterns.size());
        for (var entry : patterns.entrySet()) {
            stacks.add(new GenericStack(entry.getKey(), entry.getValue()));
        }

        stacks.sort(Comparator.comparingLong(GenericStack::amount).reversed());
        return Optional.of(new StorageCellTooltipComponent(List.of(), stacks, false, true));
    }

    @Override
    public boolean overrideStackedOnOther(ItemStack box, Slot slot, ClickAction action, Player player) {
        var pattern = slot.getItem();
        if (!canInsert(pattern, slot, action, player)) {
            return false;
        }

        // go through the slot so that machines notice the pattern being removed
        slot.set(getInventory(box).addItems(pattern));
        return true;
    }

    @Override
    public boolean overrideOtherStackedOnMe(ItemStack box, ItemStack pattern, Slot slot, ClickAction action,
            Player player, SlotAccess access) {
        if (!canInsert(pattern, slot, action, player)) {
            return false;
        }

        access.set(getInventory(box).addItems(pattern));
        return true;
    }

    private static boolean canInsert(ItemStack pattern, Slot slot, ClickAction action, Player player) {
        return action == ClickAction.SECONDARY
                && slot.allowModification(player)
                && PatternDetailsHelper.isEncodedPattern(pattern);
    }

    /**
     * Changes to the returned inventory are saved to the stack.
     */
    public static InternalInventory getInventory(ItemStack stack) {
        var inv = new AppEngInternalInventory(new InternalInventoryHost() {
            @Override
            public void saveChangedInventory(AppEngInternalInventory inv) {
                stack.set(DataComponents.CONTAINER, inv.toItemContainerContents());
            }

            @Override
            public boolean isClientSide() {
                return false; // the client also has to save changes, or it desyncs
            }
        }, SLOTS);
        inv.setEnableClientEvents(true);
        inv.setFilter(new EncodedPatternFilter());
        inv.fromItemContainerContents(stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY));
        return inv;
    }

    private static class EncodedPatternFilter implements IAEItemFilter {
        @Override
        public boolean allowInsert(InternalInventory inv, int slot, ItemStack stack) {
            return PatternDetailsHelper.isEncodedPattern(stack);
        }
    }
}
