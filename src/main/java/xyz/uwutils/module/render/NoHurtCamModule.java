package xyz.uwutils.module.render;

import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.setting.SliderSetting;

public class NoHurtCamModule extends Module {
    public static NoHurtCamModule instance;
    public static SliderSetting multiplier;

    public NoHurtCamModule(int key) {
        super("NoHurtCam", Category.render, key);
        instance = this;
    }

    public void link() {
        multiplier = (SliderSetting) ModuleManager.setting(this, "Multiplier");
    }
}
