package appeng.client.gui.implementations;

import net.minecraft.client.gui.components.Button;

import appeng.client.gui.AESubScreen;
import appeng.core.localization.GuiText;
import appeng.menu.implementations.PatternReplacementMenu;

public class PatternReplacementConfirmScreen extends AESubScreen<PatternReplacementMenu, PatternReplacementScreen> {
    private final Button confirmButton;

    public PatternReplacementConfirmScreen(PatternReplacementScreen parent) {
        super(parent, "/screens/pattern_replacement_confirm.json");

        widgets.addButton("cancel", GuiText.Cancel.text(), this::returnToParent);
        this.confirmButton = widgets.addButton("confirm", GuiText.PatternReplacementApply.text(), () -> {
            menu.apply();
            returnToParent();
        });
    }

    @Override
    protected void updateBeforeRender() {
        super.updateBeforeRender();

        setTextContent("message", GuiText.PatternReplacementConfirm.text(menu.status.changed()));
        confirmButton.active = menu.canApply();
    }
}
