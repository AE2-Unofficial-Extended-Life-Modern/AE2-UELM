package appeng.client.gui.me.crafting;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;

import appeng.client.gui.AESubScreen;
import appeng.client.gui.StackWithBounds;
import appeng.client.gui.widgets.AETextField;
import appeng.client.gui.widgets.Scrollbar;
import appeng.core.localization.GuiText;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.crafting.PatternOptimizerEntry;

public class PatternOptimizerScreen extends AESubScreen<CraftConfirmMenu, CraftConfirmScreen> {

    public record Row(int index, PatternOptimizerEntry entry) {
    }

    private final List<Row> rows = new ArrayList<>();
    private final Set<Integer> excluded = new HashSet<>();
    private final PatternOptimizerTableRenderer table;
    private final Scrollbar scrollbar;
    private final AETextField maxStepsField;
    private final Button optimizeButton;

    private long maxSteps;

    public PatternOptimizerScreen(CraftConfirmScreen parent, List<PatternOptimizerEntry> entries) {
        super(parent, "/screens/pattern_optimizer.json");

        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.get(i);
            rows.add(new Row(i, entry));
            if (entry.returnsInput()) {
                excluded.add(i);
            }
        }

        this.table = new PatternOptimizerTableRenderer(this, 9, 19);
        this.scrollbar = widgets.addScrollBar("scrollbar");

        this.maxStepsField = widgets.addTextField("maxSteps");
        this.maxStepsField.setMaxLength(12);
        this.maxStepsField.setFilter(text -> text.chars().allMatch(Character::isDigit));
        this.maxStepsField.setResponder(this::onMaxStepsChanged);

        widgets.addButton("cancel", GuiText.Cancel.text(), this::returnToParent);
        this.optimizeButton = widgets.addButton("optimize", GuiText.Optimize.text(), this::optimize);
    }

    @Override
    protected void init() {
        super.init();
        setInitialFocus(this.maxStepsField);
    }

    private void onMaxStepsChanged(String text) {
        try {
            this.maxSteps = text.isEmpty() ? 0 : Long.parseLong(text);
        } catch (NumberFormatException e) {
            this.maxSteps = 0;
        }
    }

    int getShift(Row row) {
        if (isExcluded(row)) {
            return 0;
        }
        return row.entry().getShift(maxSteps);
    }

    boolean isExcluded(Row row) {
        return excluded.contains(row.index());
    }

    private int getAffectedPatterns() {
        int affected = 0;
        for (var row : rows) {
            if (getShift(row) > 0) {
                affected++;
            }
        }
        return affected;
    }

    @Override
    protected void updateBeforeRender() {
        super.updateBeforeRender();

        setTextContent(TEXT_ID_DIALOG_TITLE, GuiText.PatternOptimizer.text());
        setTextContent("status", GuiText.PatternOptimizerAffected.text(getAffectedPatterns()));

        this.optimizeButton.active = maxSteps > 0 && getAffectedPatterns() > 0;
        this.scrollbar.setRange(0, Math.max(0, this.table.getScrollableRows(rows.size())), 1);
    }

    @Override
    public void drawFG(GuiGraphics guiGraphics, int offsetX, int offsetY, int mouseX, int mouseY) {
        this.table.clearHoveredRow();
        this.table.render(guiGraphics, mouseX, mouseY, rows, scrollbar.getCurrentScroll());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        var hovered = this.table.getHoveredRow();
        if (hovered != null && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (!excluded.remove(hovered.index())) {
                excluded.add(hovered.index());
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            optimize();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Nullable
    @Override
    public StackWithBounds getStackUnderMouse(double mouseX, double mouseY) {
        var hovered = table.getHoveredStack();
        if (hovered != null) {
            return hovered;
        }
        return super.getStackUnderMouse(mouseX, mouseY);
    }

    private void optimize() {
        if (maxSteps <= 0 || getAffectedPatterns() == 0) {
            return;
        }
        var excludedIndices = excluded.stream().mapToInt(Integer::intValue).toArray();
        returnToParent();
        menu.optimizePatterns(maxSteps, excludedIndices);
    }
}
