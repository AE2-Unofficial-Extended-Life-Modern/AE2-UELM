package appeng.blockentity.crafting;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import appeng.api.networking.GridFlags;
import appeng.api.stacks.AEKey;
import appeng.blockentity.grid.AENetworkBlockEntity;
import appeng.crafting.pattern.PatternReplacer;
import appeng.util.ConfigInventory;

public class PatternReplacementMatrixBlockEntity extends AENetworkBlockEntity {
    public static final int SLOT_FIND = 0;
    public static final int SLOT_WITH = 1;

    private static final String TAG_CONFIG = "config";
    private static final String TAG_FORMULA = "formula";
    private static final String TAG_SCOPE = "scope";

    private final ConfigInventory config = ConfigInventory.configTypes(2, this::onSettingsChanged);
    private String formula = "1";
    private PatternReplacer.Scope scope = PatternReplacer.Scope.BOTH;
    private int settingsVersion;

    public PatternReplacementMatrixBlockEntity(BlockEntityType<?> blockEntityType, BlockPos pos,
            BlockState blockState) {
        super(blockEntityType, pos, blockState);
        this.getMainNode()
                .setFlags(GridFlags.REQUIRE_CHANNEL)
                .setIdlePowerUsage(2);
    }

    public ConfigInventory getConfig() {
        return config;
    }

    @Nullable
    public AEKey getFind() {
        return config.getKey(SLOT_FIND);
    }

    @Nullable
    public AEKey getReplaceWith() {
        return config.getKey(SLOT_WITH);
    }

    public String getFormula() {
        return formula;
    }

    public void setFormula(String formula) {
        if (!this.formula.equals(formula)) {
            this.formula = formula;
            onSettingsChanged();
        }
    }

    public PatternReplacer.Scope getScope() {
        return scope;
    }

    public void setScope(PatternReplacer.Scope scope) {
        if (this.scope != scope) {
            this.scope = scope;
            onSettingsChanged();
        }
    }

    public int getSettingsVersion() {
        return settingsVersion;
    }

    public void invalidatePreview() {
        settingsVersion++;
    }

    private void onSettingsChanged() {
        settingsVersion++;
        saveChanges();
    }

    @Override
    public void loadTag(CompoundTag data) {
        super.loadTag(data);
        config.readFromChildTag(data, TAG_CONFIG);
        if (data.contains(TAG_FORMULA, Tag.TAG_STRING)) {
            formula = data.getString(TAG_FORMULA);
        }
        try {
            scope = PatternReplacer.Scope.valueOf(data.getString(TAG_SCOPE));
        } catch (IllegalArgumentException ignored) {
            scope = PatternReplacer.Scope.BOTH;
        }
    }

    @Override
    public void saveAdditional(CompoundTag data) {
        super.saveAdditional(data);
        config.writeToChildTag(data, TAG_CONFIG);
        data.putString(TAG_FORMULA, formula);
        data.putString(TAG_SCOPE, scope.name());
    }
}
