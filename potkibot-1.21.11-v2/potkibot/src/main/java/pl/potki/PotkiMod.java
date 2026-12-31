package pl.potki;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class PotkiMod implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        Config.load();
        KeyBinding.Category cat = KeyBinding.Category.create(Identifier.of("potkibot", "main"));
        KeyBinding key = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("Otwórz Potki Bot", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, cat));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.wasPressed()) mc.setScreen(new PotkiScreen());
            Bot.tick(mc);
        });
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            if (!overlay) Bot.onChat(msg.getString());
        });
    }
}
