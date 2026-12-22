package xyz.uwutils.module.render;

import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;

public class NoCameraClipModule extends Module {
    public static NoCameraClipModule instance;

    public NoCameraClipModule(int key) {
        super("NoCameraClip", Category.render, key);
        instance = this;
    }
}
