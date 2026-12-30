package appeng.client.gui.implementations;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import appeng.client.gui.style.PaletteColor;
import appeng.core.localization.GuiText;
import appeng.crafting.pattern.PatternReplacer;

public class PatternReplacementListRenderer {
    public static final int ROWS = 4;
    private static final int ROW_HEIGHT = 20;

    public record Entry(PatternReplacer.Row row, Component name, Component detail) {
    }

    private final PatternReplacementScreen screen;
    private final Font font;
    private final int x;
    private final int y;
    private final int width;

    @Nullable
    private ItemStack hoveredStack;
    @Nullable
    private Component hoveredText;

    public PatternReplacementListRenderer(PatternReplacementScreen screen, int x, int y, int width) {
        this.screen = screen;
        this.font = Minecraft.getInstance().font;
        this.x = x;
        this.y = y;
        this.width = width;
    }

    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, List<Entry> entries,
            @Nullable Component footer, int scrollOffset) {
        mouseX -= screen.getGuiLeft();
        mouseY -= screen.getGuiTop();
        hoveredStack = null;
        hoveredText = null;

        int textColor = screen.getStyle().getColor(PaletteColor.DEFAULT_TEXT_COLOR).toARGB();
        for (int i = 0; i < ROWS; i++) {
            int index = scrollOffset + i;
            int rowY = y + i * ROW_HEIGHT;
            if (index == entries.size() && footer != null) {
                guiGraphics.drawString(font, trim(footer, width - 4), x + 2, rowY + 6, textColor, false);
                break;
            }
            if (index >= entries.size()) {
                break;
            }

            var entry = entries.get(index);
            var row = entry.row();
            int stackY = rowY + 2;
            int textX = x + 20;
            drawStack(guiGraphics, row.before(), x + 2, stackY, mouseX, mouseY);
            if (row.after() != null) {
                guiGraphics.drawString(font, "→", x + 20, rowY + 6, textColor, false);
                drawStack(guiGraphics, row.after(), x + 28, stackY, mouseX, mouseY);
                textX = x + 46;
            }

            int textWidth = x + width - 2 - textX;
            guiGraphics.drawString(font, trim(entry.name(), textWidth), textX, rowY + 1, textColor, false);
            guiGraphics.drawString(font, trim(entry.detail(), textWidth), textX, rowY + 11, textColor, false);
            if (mouseX >= textX && mouseX < x + width && mouseY >= rowY && mouseY < rowY + ROW_HEIGHT) {
                hoveredText = entry.detail();
            }
        }
    }

    private void drawStack(GuiGraphics guiGraphics, ItemStack stack, int stackX, int stackY, int mouseX,
            int mouseY) {
        guiGraphics.renderItem(stack, stackX, stackY);
        if (mouseX >= stackX && mouseX < stackX + 16 && mouseY >= stackY && mouseY < stackY + 16) {
            guiGraphics.fill(stackX, stackY, stackX + 16, stackY + 16, 0x80FFFFFF);
            hoveredStack = stack;
        }
    }

    private FormattedCharSequence trim(Component text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text.getVisualOrderText();
        }
        var ellipsis = Component.literal("...").withStyle(text.getStyle());
        var cut = font.substrByWidth(text, maxWidth - font.width(ellipsis));
        return Language.getInstance().getVisualOrder(FormattedText.composite(cut, ellipsis));
    }

    @Nullable
    public ItemStack getHoveredStack() {
        return hoveredStack;
    }

    @Nullable
    public Component getHoveredText() {
        return hoveredText;
    }

    public int getScrollableRows(int size) {
        return Math.max(0, size - ROWS);
    }

    static Component skipReason(PatternReplacer.Skip skip) {
        var text = switch (skip) {
            case FRACTIONAL -> GuiText.PatternReplacementSkipFractional;
            case OVERFLOW -> GuiText.PatternReplacementSkipOverflow;
            case NO_INPUT -> GuiText.PatternReplacementSkipNoInput;
            case NO_PRIMARY_OUTPUT -> GuiText.PatternReplacementSkipNoPrimaryOutput;
            case RUNNING_JOB -> GuiText.PatternReplacementSkipRunningJob;
            case LOCKED_PROVIDER -> GuiText.PatternReplacementSkipLockedProvider;
        };
        return text.text().withStyle(ChatFormatting.RED);
    }
}
