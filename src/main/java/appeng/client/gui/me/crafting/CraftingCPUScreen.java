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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.commons.lang3.time.DurationFormatUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import appeng.api.config.CpuSelectionMode;
import appeng.api.config.Settings;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.StackWithBounds;
import appeng.client.gui.style.ScreenStyle;
import appeng.client.gui.style.TerminalStyle;
import appeng.client.gui.widgets.Scrollbar;
import appeng.client.gui.widgets.ServerSettingToggleButton;
import appeng.client.gui.widgets.SettingToggleButton;
import appeng.core.AEConfig;
import appeng.core.localization.GuiText;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatus;
import appeng.menu.me.crafting.CraftingStatusEntry;

/**
 * This screen shows the current crafting job that a crafting CPU is working on (if any).
 */
public class CraftingCPUScreen<T extends CraftingCPUMenu> extends AEBaseScreen<T> {
    private static final int MIN_ROWS = 2;

    private static final Logger LOG = LoggerFactory.getLogger(CraftingCPUScreen.class);

    private CraftingStatusTableRenderer table;

    private final Button cancel;
    private final Button suspend;

    private final Scrollbar scrollbar;

    private final SettingToggleButton<CpuSelectionMode> schedulingModeButton;

    private CraftingStatus status;

    private SettingToggleButton<appeng.api.config.TerminalStyle> terminalStyleButton;
    private final TerminalStyle terminalStyle;
    private int rows = 0;

    public CraftingCPUScreen(T menu, Inventory playerInventory, Component title, ScreenStyle style) {
        super(menu, playerInventory, title, style);

        this.terminalStyle = style.getTerminalStyle();
        if (this.terminalStyle == null) {
            // Fallback
            this.table = new CraftingStatusTableRenderer(this, 9, 19);
        } else {
            this.imageWidth = this.terminalStyle.getScreenWidth();
            this.imageHeight = this.terminalStyle.getScreenHeight(0);
        }

        this.scrollbar = widgets.addScrollBar("scrollbar", Scrollbar.BIG);

        this.cancel = this.widgets.addButton("cancel", GuiText.Cancel.text(), menu::cancelCrafting);
        this.suspend = this.widgets.addButton("suspend", GuiText.Suspend.text(), menu::toggleScheduling);

        this.schedulingModeButton = new ServerSettingToggleButton<>(Settings.CPU_SELECTION_MODE,
                CpuSelectionMode.ANY);

        // This screen is reused for the crafting status in Terminals, where it should not show the config buttons
        if (menu.allowConfiguration()) {
            this.addToLeftToolbar(this.schedulingModeButton);
        }
        if (this.terminalStyle != null) {
            var currentStyle = AEConfig.instance().getTerminalStyle();
            this.terminalStyleButton = new SettingToggleButton<>(Settings.TERMINAL_STYLE, currentStyle,
                    this::toggleTerminalStyle);
            this.addToLeftToolbar(this.terminalStyleButton);
        }
    }

    @Override
    protected void init() {
        if (this.terminalStyle != null) {
            var availableHeight = height - 2 * AEConfig.instance().getTerminalMargin();
            this.rows = Math.max(MIN_ROWS, AEConfig.instance().getTerminalStyle()
                    .getRows(this.terminalStyle.getPossibleRows(availableHeight)));

            this.imageHeight = this.terminalStyle.getScreenHeight(this.rows);
            this.table = new CraftingStatusTableRenderer(this, 9, 19, this.rows);

            if (this.scrollbar != null) {
                this.scrollbar.setHeight(this.rows * this.terminalStyle.getRow().getSrcHeight() - 1);
            }
        }

        super.init();
    }

    @Override
    protected void updateBeforeRender() {
        super.updateBeforeRender();

        // Update the dialog title with an ETA if possible
        Component title = this.getGuiDisplayName(GuiText.CraftingStatus.text());
        if (status != null) {
            final long elapsedTime = status.getElapsedTime();
            final double remainingItems = status.getRemainingItemCount();
            final double startItems = status.getStartItemCount();
            final long eta = (long) (elapsedTime / Math.max(1d, startItems - remainingItems)
                    * remainingItems);

            if (eta > 0 && !getVisualEntries().isEmpty()) {
                final long etaInMilliseconds = TimeUnit.MILLISECONDS.convert(eta, TimeUnit.NANOSECONDS);
                final String etaTimeText = DurationFormatUtils.formatDuration(etaInMilliseconds,
                        GuiText.ETAFormat.getLocal());
                title = title.copy().append(" - " + etaTimeText);
            }
        }
        // Mention that items can't be stored if applicable
        if (menu.isCantStoreItems()) {
            title = title.copy().append(" - ").append(GuiText.CantStoreItems.text().withStyle(ChatFormatting.RED));
        }
        setTextContent(TEXT_ID_DIALOG_TITLE, title);

        final int size = this.status != null ? this.status.getEntries().size() : 0;
        if (this.table != null) {
            scrollbar.setRange(0, Math.max(0, this.table.getScrollableRows(size)), 1);
        }

        this.schedulingModeButton.set(this.menu.getSchedulingMode());

        if (this.terminalStyleButton != null) {
            this.terminalStyleButton.set(AEConfig.instance().getTerminalStyle());
        }
    }

    private List<CraftingStatusEntry> getVisualEntries() {
        return this.status != null ? status.getEntries() : Collections.emptyList();
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float btn) {
        this.cancel.active = !getVisualEntries().isEmpty();
        this.suspend.active = this.cancel.active;
        this.suspend.visible = this.cancel.active;

        super.render(guiGraphics, mouseX, mouseY, btn);
    }

    @Override
    public void drawFG(GuiGraphics guiGraphics, int offsetX, int offsetY, int mouseX, int mouseY) {
        super.drawFG(guiGraphics, offsetX, offsetY, mouseX, mouseY);

        if (status != null) {
            this.table.render(guiGraphics, mouseX, mouseY, status.getEntries(), scrollbar.getCurrentScroll());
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

    @org.jetbrains.annotations.Nullable
    @Override
    public StackWithBounds getStackUnderMouse(double mouseX, double mouseY) {
        var hovered = table.getHoveredStack();
        if (hovered != null) {
            return hovered;
        }
        return super.getStackUnderMouse(mouseX, mouseY);
    }

    public void postUpdate(CraftingStatus status) {
        Map<Long, CraftingStatusEntry> entries;
        if (this.status == null || status.isFullStatus()) {
            // Start from scratch.
            // We can't just reuse the status because we have to filter out deleted entries.
            entries = new LinkedHashMap<>();
        } else {
            // Merge the status entries.
            entries = new LinkedHashMap<>(this.status.getEntries().size());
            for (CraftingStatusEntry entry : this.status.getEntries()) {
                entries.put(entry.getSerial(), entry);
            }
        }

        for (CraftingStatusEntry entry : status.getEntries()) {
            if (entry.isDeleted()) {
                entries.remove(entry.getSerial());
                continue;
            }

            CraftingStatusEntry existingEntry = entries.get(entry.getSerial());
            if (existingEntry != null) {
                entries.put(entry.getSerial(), new CraftingStatusEntry(
                        existingEntry.getSerial(),
                        existingEntry.getWhat(),
                        entry.getStoredAmount(),
                        entry.getActiveAmount(),
                        entry.getPendingAmount(),
                        entry.getPendingExternalAmount()));
            } else if (entry.getWhat() == null) {
                LOG.warn("Received an updated crafting status entry {}, but no current entry exists. {}",
                        entry,
                        status.isFullStatus());
            } else {
                entries.put(entry.getSerial(), entry);
            }
        }

        List<CraftingStatusEntry> sortedEntries = new ArrayList<>(entries.values());
        Collections.sort(sortedEntries);
        this.status = new CraftingStatus(
                true,
                status.getElapsedTime(),
                status.getRemainingItemCount(),
                status.getStartItemCount(),
                sortedEntries,
                status.isSuspended());
        this.suspend.setMessage(status.isSuspended() ? GuiText.Resume.text() : GuiText.Suspend.text());
    }

    private void toggleTerminalStyle(SettingToggleButton<appeng.api.config.TerminalStyle> button, boolean backwards) {
        var next = button.getNextValue(backwards);
        AEConfig.instance().setTerminalStyle(next);
        button.set(next);
        new ArrayList<>(this.children()).forEach(this::removeWidget);
        this.init();
    }

    protected int getVisibleRows() {
        return (terminalStyle != null && rows > 0) ? rows : 0;
    }

    protected TerminalStyle getTerminalStyle() {
        return terminalStyle;
    }
}
