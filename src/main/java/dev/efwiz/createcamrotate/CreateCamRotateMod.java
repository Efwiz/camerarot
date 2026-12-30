package dev.efwiz.createcamrotate;

import dev.efwiz.createcamrotate.client.ClientConfigScreen;
import dev.efwiz.createcamrotate.client.ClientEvents;
import dev.efwiz.createcamrotate.config.ClientConfig;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

@Mod(value = CreateCamRotateMod.MOD_ID, dist = Dist.CLIENT)
public final class CreateCamRotateMod {
    public static final String MOD_ID = "createcamrotate";

    public CreateCamRotateMod(IEventBus modEventBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC, "createcamrotate-client.toml");
        container.registerExtensionPoint(IConfigScreenFactory.class,
            (modContainer, parent) -> new ClientConfigScreen(parent));
        ClientEvents.register(modEventBus);
    }
}
