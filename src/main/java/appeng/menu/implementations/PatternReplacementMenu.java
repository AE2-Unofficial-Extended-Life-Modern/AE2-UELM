package appeng.menu.implementations;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

import appeng.blockentity.crafting.PatternReplacementMatrixBlockEntity;
import appeng.core.sync.packets.PatternReplacementPreviewPacket;
import appeng.crafting.pattern.PatternReplacer;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.guisync.GuiSync;
import appeng.menu.guisync.PacketWritable;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.slot.FakeSlot;

public class PatternReplacementMenu extends AEBaseMenu {
    private static final String ACTION_SET_FORMULA = "setFormula";
    private static final String ACTION_CYCLE_SCOPE = "cycleScope";
    private static final String ACTION_APPLY = "apply";

    public static final MenuType<PatternReplacementMenu> TYPE = MenuTypeBuilder
            .create(PatternReplacementMenu::new, PatternReplacementMatrixBlockEntity.class)
            .build("pattern_replacement");

    private final PatternReplacementMatrixBlockEntity host;

    @GuiSync(1)
    public String formula = "1";
    @GuiSync(2)
    public PatternReplacer.Scope scope = PatternReplacer.Scope.BOTH;
    @GuiSync(3)
    public Status status = new Status();

    private static final int PREVIEW_REFRESH_TICKS = 20;

    private int previewVersion = -1;
    private int ticksUntilRefresh;
    private boolean wasActive;
    private int applied = -1;
    private int appliedVersion = -1;

    private List<PatternReplacer.Row> previewRows = List.of();

    public PatternReplacementMenu(int id, Inventory playerInventory, PatternReplacementMatrixBlockEntity host) {
        super(TYPE, id, playerInventory, host);
        this.host = host;

        registerClientAction(ACTION_SET_FORMULA, String.class, this::setFormula);
        registerClientAction(ACTION_CYCLE_SCOPE, this::cycleScope);
        registerClientAction(ACTION_APPLY, this::apply);

        var config = host.getConfig().createMenuWrapper();
        addSlot(new FakeSlot(config, PatternReplacementMatrixBlockEntity.SLOT_FIND),
                SlotSemantics.PATTERN_REPLACEMENT_FIND);
        addSlot(new FakeSlot(config, PatternReplacementMatrixBlockEntity.SLOT_WITH),
                SlotSemantics.PATTERN_REPLACEMENT_WITH);

        createPlayerInventorySlots(playerInventory);
    }

    @Override
    public void broadcastChanges() {
        if (isServerSide()) {
            formula = host.getFormula();
            scope = host.getScope();

            boolean active = host.getMainNode().isActive();
            boolean settingsChanged = active != wasActive || previewVersion != host.getSettingsVersion();
            if (settingsChanged || --ticksUntilRefresh <= 0) {
                wasActive = active;
                previewVersion = host.getSettingsVersion();
                ticksUntilRefresh = PREVIEW_REFRESH_TICKS;
                updatePreview(settingsChanged);
            }
        }
        super.broadcastChanges();
    }

    private void updatePreview(boolean settingsChanged) {
        if (previewVersion != appliedVersion) {
            applied = -1;
        }
        var result = PatternReplacer.Result.EMPTY;
        var state = getState();
        if (state == State.READY) {
            result = PatternReplacer.apply(host.getMainNode().getGrid(), host.getFind(), host.getReplaceWith(),
                    PatternReplacer.parseFactor(host.getFormula()), host.getScope(),
                    CraftConfirmMenu.getPendingOptimizedPatterns(host.getLevel().getServer()), true);
            if (result.busy()) {
                state = State.BUSY;
            }
        }
        if (!sameRows(previewRows, result.rows())) {
            if (!settingsChanged) {
                applied = -1;
            }
            previewRows = result.rows();
            sendPacketToClient(new PatternReplacementPreviewPacket(previewRows));
        }
        status = new Status(state, result.changed(), result.skipped(), applied);
    }

    private static boolean sameRows(List<PatternReplacer.Row> a, List<PatternReplacer.Row> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).skip() != b.get(i).skip() || !ItemStack.matches(a.get(i).before(), b.get(i).before())
                    || !sameStack(a.get(i).after(), b.get(i).after())) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameStack(@Nullable ItemStack a, @Nullable ItemStack b) {
        return a == null || b == null ? a == b : ItemStack.matches(a, b);
    }

    private State getState() {
        var grid = host.getMainNode().getGrid();
        if (!host.getMainNode().isActive() || grid == null) {
            return State.OFFLINE;
        }
        var find = host.getFind();
        if (find == null) {
            return State.NO_FIND;
        }
        double factor = PatternReplacer.parseFactor(host.getFormula());
        if (factor == 0) {
            return State.INVALID_FORMULA;
        }
        if (PatternReplacer.isNoOp(find, host.getReplaceWith(), factor)) {
            return State.NO_CHANGE;
        }
        return State.READY;
    }

    public void setFormula(String value) {
        if (isClientSide()) {
            formula = value;
            sendClientAction(ACTION_SET_FORMULA, value);
        } else if (value != null && value.length() <= PatternReplacer.MAX_FORMULA_LENGTH) {
            host.setFormula(value.trim());
        }
    }

    public void cycleScope() {
        if (isClientSide()) {
            sendClientAction(ACTION_CYCLE_SCOPE);
        } else {
            host.setScope(host.getScope().next());
        }
    }

    public void apply() {
        if (isClientSide()) {
            sendClientAction(ACTION_APPLY);
            return;
        }

        if (getState() != State.READY) {
            return;
        }
        var grid = host.getMainNode().getGrid();
        var result = PatternReplacer.apply(grid, host.getFind(), host.getReplaceWith(),
                PatternReplacer.parseFactor(host.getFormula()), host.getScope(),
                CraftConfirmMenu.getPendingOptimizedPatterns(host.getLevel().getServer()), false);
        if (!result.busy()) {
            applied = result.changed();
        }
        CraftConfirmMenu.replanOpenMenus(host.getLevel().getServer(), grid, result.rewritten());
        host.invalidatePreview();
        appliedVersion = host.getSettingsVersion();
    }

    public boolean canApply() {
        return status.state() == State.READY && status.changed() > 0;
    }

    public List<PatternReplacer.Row> getPreviewRows() {
        return previewRows;
    }

    public void setPreviewRows(List<PatternReplacer.Row> rows) {
        this.previewRows = rows;
    }

    public enum State {
        OFFLINE,
        NO_FIND,
        INVALID_FORMULA,
        NO_CHANGE,
        BUSY,
        READY
    }

    public record Status(State state, int changed, int skipped, int applied) implements PacketWritable {
        public Status() {
            this(State.OFFLINE, 0, 0, -1);
        }

        public Status(FriendlyByteBuf data) {
            this(data.readEnum(State.class), data.readVarInt(), data.readVarInt(), data.readVarInt());
        }

        @Override
        public void writeToPacket(FriendlyByteBuf data) {
            data.writeEnum(state);
            data.writeVarInt(changed);
            data.writeVarInt(skipped);
            data.writeVarInt(applied);
        }
    }
}
