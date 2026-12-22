package xyz.uwutils.gui.moon;

import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;

import java.util.ArrayList;
import java.util.List;

/** Maps the OpenB4 module registry onto the five ClickGUI columns. */
public final class MoonBridge {

    private MoonBridge() {
    }

    public static ModuleCategory categoryOf(Module module) {
        Category category = module.moduleCategory();
        if (category == null) {
            return ModuleCategory.EXPLOITS;
        }
        switch (category) {
            case combat:
                return ModuleCategory.COMBAT;
            case player:
                return ModuleCategory.PLAYER;
            case movement:
                return ModuleCategory.MOVEMENT;
            case render:
                return ModuleCategory.VISUAL;
            default:
                return ModuleCategory.EXPLOITS;
        }
    }

    public static List<Module> modulesFor(ModuleCategory category) {
        List<Module> modules = new ArrayList<Module>();
        for (Module module : ModuleManager.modules) {
            if (module == null || module == ModuleManager.gui || module instanceof xyz.uwutils.module.ProfileManagerModule) {
                continue;
            }
            if (categoryOf(module) == category) {
                modules.add(module);
            }
        }
        return modules;
    }
}
