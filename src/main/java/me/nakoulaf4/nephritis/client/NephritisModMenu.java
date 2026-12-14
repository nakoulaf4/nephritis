package me.nakoulaf4.nephritis.client;

//? if fabric {
/*import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

public final class NephritisModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return NephritisConfigScreen::new;
    }
}
*///? } else {
public final class NephritisModMenu {
    private NephritisModMenu() {}
}
//? }
