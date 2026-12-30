package appeng.client.gui.implementations;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AmountFormat;
import appeng.api.stacks.GenericStack;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.style.PaletteColor;
import appeng.client.gui.style.ScreenStyle;
import appeng.client.gui.widgets.AETextField;
import appeng.client.gui.widgets.Scrollbar;
import appeng.core.localization.GuiText;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.crafting.pattern.PatternReplacer;
import appeng.menu.implementations.PatternReplacementMenu;

public class PatternReplacementScreen extends AEBaseScreen<PatternReplacementMenu> {

    private final AETextField formulaField;
    private final Button scopeButton;
    private final Button applyButton;
    private final Scrollbar scrollbar;
    private final PatternReplacementListRenderer list;
    private final int normalTextColor;
    private final int errorTextColor;

    @Nullable
    private String lastSyncedFormula;
    @Nullable
    private List<PatternReplacer.Row> shownRows;
    private List<PatternReplacementListRenderer.Entry> entries = List.of();

    public PatternReplacementScreen(PatternReplacementMenu menu, Inventory playerInventory, Component title,
            ScreenStyle style) {
        super(menu, playerInventory, title, style);

        this.formulaField = widgets.addTextField("formula");
        this.formulaField.setMaxLength(PatternReplacer.MAX_FORMULA_LENGTH);
        this.formulaField.setResponder(this::onFormulaChanged);
        this.normalTextColor = style.getColor(PaletteColor.TEXTFIELD_TEXT).toARGB();
        this.errorTextColor = style.getColor(PaletteColor.TEXTFIELD_ERROR).toARGB();

        this.scopeButton = widgets.addButton("scope", getScopeText(), menu::cycleScope);
        this.applyButton = widgets.addButton("apply", GuiText.PatternReplacementApply.text(),
                () -> switchToScreen(new PatternReplacementConfirmScreen(this)));
        this.scrollbar = widgets.addScrollBar("scrollbar");
        this.list = new PatternReplacementListRenderer(this, 8, 70, 146);
    }

    @Override
    protected void updateBeforeRender() {
        super.updateBeforeRender();

        if (!formulaField.isFocused()) {
            if (!menu.formula.equals(lastSyncedFormula)) {
                formulaField.setValue(menu.formula);
            }
            lastSyncedFormula = menu.formula;
        }

        scopeButton.setMessage(getScopeText());

        var rows = menu.getPreviewRows();
        if (rows != shownRows) {
            shownRows = rows;
            entries = createEntries(rows);
        }

        var status = menu.status;
        applyButton.active = menu.canApply();
        setTextContent("totals", getStatusText(status));
        scrollbar.setRange(0, list.getScrollableRows(entries.size() + (getFooter() != null ? 1 : 0)), 1);
    }

    private Component getScopeText() {
        return switch (menu.scope) {
            case INPUTS -> GuiText.PatternReplacementScopeInputs.text();
            case OUTPUTS -> GuiText.PatternReplacementScopeOutputs.text();
            case BOTH -> GuiText.PatternReplacementScopeBoth.text();
        };
    }

    private Component getStatusText(PatternReplacementMenu.Status status) {
        return switch (status.state()) {
            case OFFLINE -> GuiText.PatternReplacementOffline.text().withStyle(ChatFormatting.RED);
            case NO_FIND, NO_CHANGE -> Component.empty();
            case INVALID_FORMULA -> GuiText.PatternReplacementInvalidAmount.text().withStyle(ChatFormatting.RED);
            case BUSY -> GuiText.PatternReplacementBusy.text().withStyle(ChatFormatting.RED);
            case READY -> {
                if (status.applied() >= 0) {
                    yield GuiText.PatternReplacementApplied.text(status.applied())
                            .withStyle(ChatFormatting.DARK_GREEN);
                }
                yield GuiText.PatternReplacementTotals.text(status.changed(), status.skipped());
            }
        };
    }

    @Nullable
    private Component getFooter() {
        var status = menu.status;
        if (status.state() == PatternReplacementMenu.State.READY
                && entries.size() < status.changed() + status.skipped()) {
            return GuiText.PatternReplacementShown.text(entries.size()).withStyle(ChatFormatting.GRAY);
        }
        return null;
    }

    private List<PatternReplacementListRenderer.Entry> createEntries(List<PatternReplacer.Row> rows) {
        var level = minecraft.level;
        var entries = new ArrayList<PatternReplacementListRenderer.Entry>(rows.size());
        for (var row : rows) {
            var before = PatternDetailsHelper.decodePattern(row.before(), level);
            var name = before != null
                    ? before.getPrimaryOutput().what().getDisplayName()
                    : row.before().getHoverName();

            Component detail;
            if (row.skip() != null) {
                detail = PatternReplacementListRenderer.skipReason(row.skip());
            } else {
                var after = row.after() != null ? PatternDetailsHelper.decodePattern(row.after(), level) : null;
                detail = before instanceof AEProcessingPattern b && after instanceof AEProcessingPattern a
                        ? describeChange(b, a)
                        : Component.empty();
            }
            entries.add(new PatternReplacementListRenderer.Entry(row, name, detail));
        }
        return entries;
    }

    private static Component describeChange(AEProcessingPattern before, AEProcessingPattern after) {
        var change = describeChange(before.getSparseInputs(), after.getSparseInputs());
        if (change == null) {
            change = describeChange(before.getSparseOutputs(), after.getSparseOutputs());
        }
        return change != null ? change : Component.empty();
    }

    @Nullable
    private static Component describeChange(GenericStack[] before, GenericStack[] after) {
        for (int i = 0; i < before.length; i++) {
            var newStack = i < after.length ? after[i] : null;
            if (before[i] != null && !before[i].equals(newStack)) {
                var replacement = newStack != null ? describe(newStack) : GuiText.PatternReplacementRemoved.text();
                return GuiText.PatternReplacementChange.text(describe(before[i]), replacement)
                        .withStyle(ChatFormatting.DARK_GREEN);
            }
        }
        return null;
    }

    private static Component describe(GenericStack stack) {
        return Component.literal(stack.what().formatAmount(stack.amount(), AmountFormat.FULL) + " ")
                .append(stack.what().getDisplayName());
    }

    private void onFormulaChanged(String formula) {
        boolean valid = PatternReplacer.parseFactor(formula) > 0;
        formulaField.setTextColor(valid ? normalTextColor : errorTextColor);
        if (formulaField.isFocused()) {
            menu.setFormula(formula);
        }
    }

    @Override
    public void drawFG(GuiGraphics guiGraphics, int offsetX, int offsetY, int mouseX, int mouseY) {
        super.drawFG(guiGraphics, offsetX, offsetY, mouseX, mouseY);
        list.render(guiGraphics, mouseX, mouseY, entries, getFooter(), scrollbar.getCurrentScroll());
    }

    @Override
    protected void renderTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        var hoveredStack = list.getHoveredStack();
        var hoveredText = list.getHoveredText();
        if (hoveredStack != null) {
            guiGraphics.renderTooltip(font, hoveredStack, mouseX, mouseY);
        } else if (hoveredText != null && !hoveredText.getString().isEmpty()) {
            drawTooltip(guiGraphics, mouseX, mouseY, List.of(hoveredText));
        } else {
            super.renderTooltip(guiGraphics, mouseX, mouseY);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && formulaField.isFocused()) {
            formulaField.setFocused(false);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
