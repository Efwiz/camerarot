package dev.efwiz.createcamrotate.client;

import dev.efwiz.createcamrotate.config.ClientConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

/** In-game client config screen with independent axis direction switches. */
public final class ClientConfigScreen extends Screen {
    private final Screen parent;

    public ClientConfigScreen(Screen parent) {
        super(Component.translatable("screen.createcamrotate.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - 150;
        int top = height / 4;

        addRenderableWidget(Button.builder(enabledLabel(), button -> {
            ClientConfig.ENABLED.set(!ClientConfig.ENABLED.get());
            ClientConfig.SPEC.save();
            button.setMessage(enabledLabel());
        }).bounds(left, top, 300, 24).build());

        addAxisButton(left, top + 34, "yaw", ClientConfig.REVERSE_YAW);
        addAxisButton(left, top + 64, "pitch", ClientConfig.REVERSE_PITCH);
        addAxisButton(left, top + 94, "roll", ClientConfig.REVERSE_ROLL);

        addRenderableWidget(Button.builder(Component.translatable("screen.createcamrotate.reset"), button -> {
            ClientConfig.REVERSE_YAW.set(false);
            ClientConfig.REVERSE_PITCH.set(true);
            ClientConfig.REVERSE_ROLL.set(true);
            ClientConfig.ENABLED.set(true);
            ClientConfig.SPEC.save();
            rebuildWidgets();
        }).bounds(left, top + 130, 145, 24).build());

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
            .bounds(left + 155, top + 130, 145, 24).build());
    }

    private void addAxisButton(int x, int y, String axis, ModConfigSpec.BooleanValue value) {
        addRenderableWidget(Button.builder(axisLabel(axis, value.get()), button -> {
            value.set(!value.get());
            ClientConfig.SPEC.save();
            button.setMessage(axisLabel(axis, value.get()));
        }).bounds(x, y, 300, 24).build());
    }

    private static Component enabledLabel() {
        return Component.translatable("screen.createcamrotate.enabled",
            Component.translatable(ClientConfig.ENABLED.get() ? "options.on" : "options.off"));
    }

    private static Component axisLabel(String axis, boolean reversed) {
        return Component.translatable("screen.createcamrotate.axis." + axis,
            Component.translatable(reversed ? "screen.createcamrotate.reverse" : "screen.createcamrotate.normal"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, height / 4 - 28, 0xFFFFFF);
        graphics.drawCenteredString(font, Component.translatable("screen.createcamrotate.hint"),
            width / 2, height / 4 + 166, 0xAAAAAA);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
