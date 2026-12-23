package appeng.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;

import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.ScreenColor;

/**
 * Tints vanilla buttons with the screen color, only in AE screens.
 */
@Mixin(AbstractButton.class)
public class AbstractButtonMixin {
    @ModifyArg(method = "renderWidget", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;setColor(FFFF)V", ordinal = 0), index = 0)
    private float ae2$tintRed(float red) {
        return ae2$isThemed() ? red * ScreenColor.getRed() : red;
    }

    @ModifyArg(method = "renderWidget", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;setColor(FFFF)V", ordinal = 0), index = 1)
    private float ae2$tintGreen(float green) {
        return ae2$isThemed() ? green * ScreenColor.getGreen() : green;
    }

    @ModifyArg(method = "renderWidget", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;setColor(FFFF)V", ordinal = 0), index = 2)
    private float ae2$tintBlue(float blue) {
        return ae2$isThemed() ? blue * ScreenColor.getBlue() : blue;
    }

    @Unique
    private static boolean ae2$isThemed() {
        return Minecraft.getInstance().screen instanceof AEBaseScreen<?>;
    }
}
