package appeng.client.render;

import java.util.ArrayList;

import org.joml.Matrix4f;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.renderer.MultiBufferSource;

import appeng.api.client.AEKeyRendering;
import appeng.crafting.pattern.PatternTooltipComponent;

public record PatternClientTooltipComponent(PatternTooltipComponent component) implements ClientTooltipComponent {
    private static final int ICON_GUTTER = 12;

    private static int rowHeight(Font font) {
        return font.lineHeight + 1;
    }

    @Override
    public int getHeight() {
        return rowHeight(Minecraft.getInstance().font) * component.lines().size();
    }

    @Override
    public int getWidth(Font font) {
        int maxWidth = 0;
        for (var line : component.lines()) {
            var width = font.width(line.text()) + (line.hasIcon() ? ICON_GUTTER : 0);
            maxWidth = Math.max(maxWidth, width);
        }
        return maxWidth;
    }

    @Override
    public void renderText(Font font, int x, int y, Matrix4f matrix, MultiBufferSource.BufferSource bufferSource) {
        var currentY = y;
        for (var line : component.lines()) {
            var lineX = line.hasIcon() ? x + ICON_GUTTER : x;
            font.drawInBatch(line.text(), lineX, currentY, 0xFFFFFFFF, true, matrix, bufferSource,
                    Font.DisplayMode.NORMAL, 0, 0xF000F0);
            currentY += rowHeight(font);
        }
    }

    @Override
    public void renderImage(Font font, int x, int y, GuiGraphics guiGraphics) {
        x += 1; // center it between the border and text
        var mc = Minecraft.getInstance();
        var icons = new ArrayList<>(component.outputs());
        icons.addAll(component.inputs());
        var iconIt = icons.iterator();
        int currentY = y;
        var poseStack = guiGraphics.pose();
        poseStack.pushPose();
        poseStack.scale(.5f, .5f, 1); // halve the icon size
        for (var line : component.lines()) {
            if (line.hasIcon() && iconIt.hasNext()) {
                AEKeyRendering.drawInGui(mc, guiGraphics, x * 2, currentY * 2, iconIt.next());
            }
            currentY += rowHeight(font);
        }
        poseStack.popPose();
    }
}
