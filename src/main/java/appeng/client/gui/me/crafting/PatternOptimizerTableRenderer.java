package appeng.client.gui.me.crafting;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.core.localization.GuiText;
import appeng.util.ReadableNumberConverter;

public class PatternOptimizerTableRenderer extends AbstractTableRenderer<PatternOptimizerScreen.Row> {

    private static final int ROWS = 5;

    private final PatternOptimizerScreen screen;

    @Nullable
    private PatternOptimizerScreen.Row hoveredRow;

    public PatternOptimizerTableRenderer(PatternOptimizerScreen screen, int x, int y) {
        super(screen, x, y, ROWS);
        this.screen = screen;
    }

    @Nullable
    public PatternOptimizerScreen.Row getHoveredRow() {
        return hoveredRow;
    }

    public void clearHoveredRow() {
        hoveredRow = null;
    }

    @Override
    protected List<Component> getEntryDescription(PatternOptimizerScreen.Row row) {
        var lines = new ArrayList<Component>(3);
        lines.add(GuiText.PatternOptimizerSteps.text(ReadableNumberConverter.format(row.entry().times(), 5)));
        int shift = screen.getShift(row);
        if (shift > 0) {
            lines.add(GuiText.PatternOptimizerMultiplier.text(ReadableNumberConverter.format(1L << shift, 5)));
            lines.add(GuiText.PatternOptimizerNewSteps.text(
                    ReadableNumberConverter.format(row.entry().stepsAfter(shift), 5)));
        }
        return lines;
    }

    @Override
    protected AEKey getEntryStack(PatternOptimizerScreen.Row row) {
        return row.entry().output().what();
    }

    @Override
    protected List<Component> getEntryTooltip(PatternOptimizerScreen.Row row) {
        hoveredRow = row;

        var entry = row.entry();
        var what = entry.output().what();
        long outputAmount = entry.output().amount();
        int shift = screen.getShift(row);

        var lines = AEKeyRendering.getTooltip(what);
        lines.add(GuiText.PatternOptimizerSteps.text(String.format("%,d", entry.times())));
        lines.add(GuiText.PatternOptimizerCurrentOutput.text(what.formatAmount(outputAmount, AmountFormat.FULL)));
        if (shift > 0) {
            lines.add(GuiText.PatternOptimizerMultiplier.text(String.format("%,d", 1L << shift)));
            lines.add(GuiText.PatternOptimizerNewSteps.text(String.format("%,d", entry.stepsAfter(shift))));
            lines.add(GuiText.PatternOptimizerNewOutput
                    .text(what.formatAmount(outputAmount << shift, AmountFormat.FULL)));
        }
        if (screen.isExcluded(row)) {
            lines.add(GuiText.PatternOptimizerExcluded.text().withStyle(ChatFormatting.RED));
        }
        return lines;
    }

    @Override
    protected int getEntryOverlayColor(PatternOptimizerScreen.Row row) {
        if (screen.isExcluded(row)) {
            return 0x40FF0000;
        }
        return screen.getShift(row) > 0 ? 0 : 0x30000000;
    }
}
