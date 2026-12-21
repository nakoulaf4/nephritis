package me.nakoulaf4.nephritis.client;

//? if forge {
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.fml.ModLoadingContext;
//? } else if neoforge {
/*import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
*///? } else {
/*import net.fabricmc.api.ClientModInitializer;
*///? }

//? if fabric {
/*public final class NephritisClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        NetworkClient.register();
    }
}
*///? } else {
public final class NephritisClient {
    private NephritisClient() {}

    //? if forge {
    public static void register() {
        NetworkClient.register();
        ModLoadingContext.get().registerExtensionPoint(
            ConfigScreenHandler.ConfigScreenFactory.class,
            () -> new ConfigScreenHandler.ConfigScreenFactory((mc, parent) -> new NephritisConfigScreen(parent))
        );
    }
    //? } else if neoforge {
    /*public static void register(ModContainer container) {
        NetworkClient.register();
        container.registerExtensionPoint(
            IConfigScreenFactory.class,
            (modContainer, parent) -> new NephritisConfigScreen(parent)
        );
    }
    *///? }
}
//? }
