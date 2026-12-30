package appeng.client.gui.implementations;

import java.util.regex.Pattern;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.style.ScreenStyle;
import appeng.client.gui.widgets.AETextField;
import appeng.core.AEConfig;
import appeng.core.localization.GuiText;
import appeng.menu.implementations.ColorizerMenu;

public class ColorizerScreen extends AEBaseScreen<ColorizerMenu> {
    private static final Pattern HEX_COLOR = Pattern.compile("#?[0-9a-fA-F]{6}");

    private final ColorSlider redSlider = new ColorSlider(GuiText.Red);
    private final ColorSlider greenSlider = new ColorSlider(GuiText.Green);
    private final ColorSlider blueSlider = new ColorSlider(GuiText.Blue);
    private final AETextField hexInput;

    private int currentColor;

    public ColorizerScreen(ColorizerMenu menu, Inventory playerInventory, Component title, ScreenStyle style) {
        super(menu, playerInventory, title, style);

        this.widgets.add("redSlider", this.redSlider);
        this.widgets.add("greenSlider", this.greenSlider);
        this.widgets.add("blueSlider", this.blueSlider);
        this.widgets.add("preview", new ColorPreview());

        this.hexInput = this.widgets.addTextField("hexInput");
        this.hexInput.setMaxLength(7);
        this.hexInput.setResponder(this::onHexChanged);

        this.widgets.addButton("confirm", GuiText.Confirm.text(), () -> {
            AEConfig.instance().setScreenColor(this.currentColor);
            this.onClose();
        });

        this.hexInput.setValue(toHex(AEConfig.instance().getScreenColor()));
    }

    private static String toHex(int color) {
        return String.format("#%06X", color);
    }

    private void onHexChanged(String hex) {
        if (!HEX_COLOR.matcher(hex).matches()) {
            return;
        }

        this.currentColor = Integer.parseInt(hex.replace("#", ""), 16);
        this.redSlider.setChannel(this.currentColor >> 16 & 0xFF);
        this.greenSlider.setChannel(this.currentColor >> 8 & 0xFF);
        this.blueSlider.setChannel(this.currentColor & 0xFF);
    }

    private void onSliderChanged() {
        var color = this.redSlider.getChannel() << 16 | this.greenSlider.getChannel() << 8
                | this.blueSlider.getChannel();
        this.hexInput.setValue(toHex(color));
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && this.isDragging() && this.getFocused() instanceof ColorSlider slider) {
            return slider.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    private class ColorSlider extends AbstractSliderButton {
        private final GuiText label;

        private ColorSlider(GuiText label) {
            super(0, 0, 0, 0, Component.empty(), 0);
            this.label = label;
            this.updateMessage();
        }

        private int getChannel() {
            return (int) Math.round(this.value * 255);
        }

        private void setChannel(int channel) {
            this.value = channel / 255.0;
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            this.setMessage(CommonComponents.optionNameValue(this.label.text(),
                    Component.literal(String.valueOf(this.getChannel()))));
        }

        @Override
        protected void applyValue() {
            ColorizerScreen.this.onSliderChanged();
        }
    }

    private class ColorPreview extends AbstractWidget {
        private ColorPreview() {
            super(0, 0, 0, 0, Component.empty());
            this.active = false;
        }

        @Override
        protected void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
            guiGraphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(),
                    0xFF000000 | ColorizerScreen.this.currentColor);
            guiGraphics.renderOutline(getX(), getY(), getWidth(), getHeight(), 0xFFFFFFFF);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narrationElementOutput) {
        }
    }
}
