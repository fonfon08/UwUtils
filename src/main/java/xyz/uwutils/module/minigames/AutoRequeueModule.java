package xyz.uwutils.module.minigames;

import xyz.uwutils.util.MathUtils;
import xyz.uwutils.util.PlayerUtils;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.setting.SliderSetting;
import net.minecraft.event.ClickEvent;
import net.minecraft.util.IChatComponent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;

public class AutoRequeueModule extends Module {
    public static AutoRequeueModule instance;
    public static SliderSetting delay;
    private static String command;
    private static int ticks, waitTicks;

    public AutoRequeueModule(int key) {
        super("AutoRequeue", Category.minigames, key);
        instance = this;
    }

    public void link() {
        delay = (SliderSetting) ModuleManager.setting(this, "Delay");
    }

    @Override
    public void onChat(ClientChatReceivedEvent e, String s) {
        if (s.charAt(0) != 'Y' || !s.contains("Want to play again?")) {
            return;
        }
        for (IChatComponent c : e.message.getSiblings()) {
            ClickEvent click = c.getChatStyle().getChatClickEvent();
            if (click == null || click.getAction() != ClickEvent.Action.RUN_COMMAND) continue;
            command = click.getValue();
            waitTicks = (int) (delay.getInput() * 20.0 + (double) MathUtils.randomInt(1));
            break;
        }
    }

    @Override
    public void onPreUpdate() {
        if (command != null && ++ticks >= waitTicks) {
            PlayerUtils.sendChatMessage(command);
            instance.onDisable();
        }
    }

    @Override
    public void onDisable() {
        command = null;
        ticks = 0;
    }
}
