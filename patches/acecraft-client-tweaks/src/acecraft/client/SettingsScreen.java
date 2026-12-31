package acecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Opens with F9, or with the Config button in the list of mods. */
public final class SettingsScreen extends OptionsSubScreen {
    public SettingsScreen(Screen last) { super(last, Minecraft.getInstance().options, Component.translatable("acecraft_client.settings")); }

    @Override
    protected void addOptions() {
        list.addHeader(Component.translatable("acecraft_client.settings.show"));
        list.addSmall(Settings.VIEW, Settings.SAFE, Settings.NIGHT, Settings.REMEMBER);
        list.addHeader(Component.translatable("acecraft_client.settings.look"));
        list.addSmall(Settings.REACH, Settings.SIZE, Settings.LINES, Settings.NOW_COLOR, Settings.NIGHT_COLOR, Settings.SAFE_COLOR);
        list.addHeader(Component.translatable("acecraft_client.settings.torch"));
        list.addSmall(Settings.TORCH_WHERE, Settings.TORCH_GAP, Settings.TORCH_FROM, Settings.TORCH_START);
    }

    @Override
    protected void addFooter() {
        LinearLayout row = layout.addToFooter(LinearLayout.horizontal().spacing(8));
        row.addChild(Button.builder(Component.translatable("acecraft_client.settings.reset"), b -> { Settings.usual(); rebuildWidgets(); }).width(150).build());
        row.addChild(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).width(150).build());
    }

    @Override
    public void removed() { super.removed(); Settings.save(); }
}
