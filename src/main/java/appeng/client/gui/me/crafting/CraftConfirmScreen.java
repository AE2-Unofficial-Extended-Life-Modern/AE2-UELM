/*
 * This file is part of Applied Energistics 2.
 * Copyright (c) 2013 - 2014, AlgorithmX2, All rights reserved.
 *
 * Applied Energistics 2 is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Applied Energistics 2 is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Applied Energistics 2.  If not, see <http://www.gnu.org/licenses/lgpl>.
 */

package appeng.client.gui.me.crafting;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import appeng.api.config.ActionItems;
import appeng.api.config.Settings;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.AESubScreen;
import appeng.client.gui.Icon;
import appeng.client.gui.StackWithBounds;
import appeng.client.gui.style.ScreenStyle;
import appeng.client.gui.style.TerminalStyle;
import appeng.client.gui.widgets.ActionButton;
import appeng.client.gui.widgets.IconButton;
import appeng.client.gui.widgets.Scrollbar;
import appeng.client.gui.widgets.SettingToggleButton;
import appeng.core.AEConfig;
import appeng.core.localization.ButtonToolTips;
import appeng.core.localization.GuiText;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.crafting.CraftingPlanSummary;

/**
 * This screen shows the computed crafting plan and allows the player to select a CPU on which it should be scheduled
 * for crafting.
 */
public class CraftConfirmScreen extends AEBaseScreen<CraftConfirmMenu> {

    private CraftConfirmTableRenderer table;

    private final Button start;
    private final Button selectCPU;
    private final Scrollbar scrollbar;

    private SettingToggleButton<appeng.api.config.TerminalStyle> terminalStyleButton;
    private IconButton exportButton;
    private final ActionButton optimizeButton;

    private final TerminalStyle terminalStyle;
    private int rows = 0;

    public CraftConfirmScreen(CraftConfirmMenu menu, Inventory playerInventory, Component title,
            ScreenStyle style) {
        super(menu, playerInventory, title, style);
        this.terminalStyle = style.getTerminalStyle();
        if (this.terminalStyle == null) {
            this.table = new CraftConfirmTableRenderer(this, 9, 19);
        } else {
            this.imageWidth = this.terminalStyle.getScreenWidth();
            this.imageHeight = this.terminalStyle.getScreenHeight(0);
        }

        this.scrollbar = widgets.addScrollBar("scrollbar");

        this.start = widgets.addButton("start", GuiText.Start.text(), this::start);
        this.start.active = false;

        this.selectCPU = widgets.addButton("selectCpu", getNextCpuButtonLabel(), this::selectNextCpu);
        this.selectCPU.active = false;

        widgets.addButton("cancel", GuiText.Cancel.text(), menu::goBack);

        if (this.terminalStyle != null) {
            var currentStyle = AEConfig.instance().getTerminalStyle();
            this.terminalStyleButton = new SettingToggleButton<>(Settings.TERMINAL_STYLE, currentStyle,
                    this::toggleTerminalStyle);
            this.addToLeftToolbar(this.terminalStyleButton);

            this.exportButton = this.addToLeftToolbar(new IconButton(btn -> exportImage()) {
                @Override
                protected Icon getIcon() {
                    return Icon.EXPORT_IMAGE;
                }

                @Override
                public List<Component> getTooltipMessage() {
                    return List.of(ButtonToolTips.ExportCraftingPlan.text(),
                            ButtonToolTips.ExportCraftingPlanHint.text());
                }
            });
            this.exportButton.active = false;
        }

        this.optimizeButton = this.addToLeftToolbar(
                new ActionButton(ActionItems.OPTIMIZE_PATTERNS, menu::requestPatternOptimizer));
        this.optimizeButton.active = false;
    }

    @Override
    protected void init() {
        if (this.terminalStyle != null) {
            var availableHeight = height - 2 * AEConfig.instance().getTerminalMargin();
            this.rows = Math.max(2, AEConfig.instance().getTerminalStyle()
                    .getRows(this.terminalStyle.getPossibleRows(availableHeight)));

            this.imageHeight = this.terminalStyle.getScreenHeight(this.rows);
            this.table = new CraftConfirmTableRenderer(this, 9, 19, this.rows);

            if (this.scrollbar != null) {
                this.scrollbar.setHeight(this.rows * this.terminalStyle.getRow().getSrcHeight() - 1);
            }
        }
        super.init();
    }

    @Override
    protected void updateBeforeRender() {
        super.updateBeforeRender();

        var errorResult = menu.submitError.result();
        if (errorResult != null && errorResult.errorCode() != null) {
            switchToScreen(new CraftErrorScreen(this, errorResult.errorCode(), errorResult.errorDetail()));
            return;
        }

        this.selectCPU.setMessage(getNextCpuButtonLabel());

        CraftingPlanSummary plan = menu.getPlan();
        boolean hasPlan = plan != null;
        boolean forceRequired = hasPlan && plan.isSimulation();
        this.start.active = hasPlan && !this.menu.hasNoCPU() && (!forceRequired || hasShiftDown());
        if (forceRequired) {
            this.start.setTooltip(Tooltip.create(ButtonToolTips.ForceStart.text()));
        }
        this.selectCPU.active = hasPlan;
        if (this.exportButton != null) {
            this.exportButton.active = hasPlan;
        }
        this.optimizeButton.active = hasPlan && !plan.isSimulation() && menu.canOptimizePatterns;

        var optimizerEntries = menu.takePatternOptimizerEntries();
        if (optimizerEntries != null) {
            switchToScreen(new PatternOptimizerScreen(this, optimizerEntries));
            return;
        }

        // Show additional status about the selected CPU and plan when the planning is done
        Component planDetails = GuiText.CalculatingWait.text();
        Component cpuDetails = Component.empty();
        if (plan != null) {
            String byteUsed = NumberFormat.getInstance().format(plan.getUsedBytes());
            planDetails = GuiText.BytesUsed.text(byteUsed);

            if (plan.isSimulation()) {
                cpuDetails = GuiText.PartialPlan.text();
            } else if (this.menu.getCpuAvailableBytes() > 0) {
                cpuDetails = GuiText.ConfirmCraftCpuStatus.text(
                        this.menu.getCpuAvailableBytes(),
                        this.menu.getCpuCoProcessors());
            } else {
                cpuDetails = GuiText.ConfirmCraftNoCpu.text();
            }
        }

        setTextContent(TEXT_ID_DIALOG_TITLE, GuiText.CraftingPlan.text(planDetails));
        setTextContent("cpu_status", cpuDetails);

        final int size = plan != null ? plan.getEntries().size() : 0;
        if (this.table != null) {
            scrollbar.setRange(0, Math.max(0, this.table.getScrollableRows(size)), 1);
        }
        if (this.terminalStyleButton != null) {
            this.terminalStyleButton.set(AEConfig.instance().getTerminalStyle());
        }
    }

    @Override
    protected <P extends AEBaseScreen<CraftConfirmMenu>> void onReturnFromSubScreen(
            AESubScreen<CraftConfirmMenu, P> subScreen) {
        super.onReturnFromSubScreen(subScreen);
        menu.takePatternOptimizerEntries();
    }

    static Component getPlanTitle(@Nullable CraftingPlanSummary plan) {
        if (plan == null) {
            return GuiText.CraftingPlan.text(GuiText.CalculatingWait.text());
        }
        String byteUsed = NumberFormat.getInstance().format(plan.getUsedBytes());
        return GuiText.CraftingPlan.text(GuiText.BytesUsed.text(byteUsed));
    }

    private Component getNextCpuButtonLabel() {
        if (this.menu.hasNoCPU()) {
            return GuiText.NoCraftingCPUs.text();
        }

        Component cpuName;
        if (this.menu.cpuName == null) {
            cpuName = GuiText.Automatic.text();
        } else {
            cpuName = this.menu.cpuName;
        }

        return GuiText.SelectedCraftingCPU.text(cpuName);
    }

    @Override
    public void drawFG(GuiGraphics guiGraphics, int offsetX, int offsetY, int mouseX,
            int mouseY) {

        CraftingPlanSummary plan = menu.getPlan();
        if (plan != null && this.table != null) {
            this.table.render(guiGraphics, mouseX, mouseY, plan.getEntries(), scrollbar.getCurrentScroll());
        }

    }

    @Override
    public void drawBG(GuiGraphics guiGraphics, int offsetX, int offsetY, int mouseX, int mouseY, float partialTicks) {
        if (this.terminalStyle == null) {
            super.drawBG(guiGraphics, offsetX, offsetY, mouseX, mouseY, partialTicks);
            return;
        }

        terminalStyle.getHeader()
                .dest(offsetX, offsetY)
                .blitThemed(guiGraphics);

        int y = offsetY + terminalStyle.getHeader().getSrcHeight();

        int rowsToDraw = Math.max(2, this.rows);
        for (int i = 0; i < rowsToDraw; i++) {
            var blitter = terminalStyle.getRow();
            if (i == 0) {
                blitter = terminalStyle.getFirstRow();
            } else if (i + 1 == rowsToDraw) {
                blitter = terminalStyle.getLastRow();
            }
            blitter.dest(offsetX, y).blitThemed(guiGraphics);
            y += terminalStyle.getRow().getSrcHeight();
        }
        terminalStyle.getBottom().dest(offsetX, y - 1).blitThemed(guiGraphics);
    }

    @Nullable
    @Override
    public StackWithBounds getStackUnderMouse(double mouseX, double mouseY) {
        if (this.table != null) {
            var hovered = table.getHoveredStack();
            if (hovered != null) {
                return hovered;
            }
        }
        return super.getStackUnderMouse(mouseX, mouseY);
    }

    // Allow players to confirm a craft via the enter key
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int p_keyPressed_3_) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            this.start();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, p_keyPressed_3_);
    }

    private void selectNextCpu() {
        getMenu().cycleSelectedCPU(!isHandlingRightClick());
    }

    private void start() {
        var plan = getMenu().getPlan();
        if (plan == null || getMenu().hasNoCPU()) {
            return;
        }

        boolean allowMissing = plan.isSimulation() && hasShiftDown();
        if (!plan.isSimulation() || allowMissing) {
            getMenu().startJob(allowMissing);
        }
    }

    private void exportImage() {
        var plan = getMenu().getPlan();
        if (plan != null && this.terminalStyle != null) {
            CraftingPlanImageExporter.export(this, plan, this.terminalStyle);
        }
    }

    private void toggleTerminalStyle(SettingToggleButton<appeng.api.config.TerminalStyle> btn, boolean backwards) {
        var next = btn.getNextValue(backwards);
        AEConfig.instance().setTerminalStyle(next);
        btn.set(next);
        new ArrayList<>(this.children()).forEach(this::removeWidget);
        this.init();
    }
}
