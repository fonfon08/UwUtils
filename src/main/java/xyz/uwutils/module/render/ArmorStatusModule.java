package xyz.uwutils.module.render;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.item.ItemStack;
import xyz.uwutils.gui.moon.MoonFonts;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.util.RenderUtils;

/**
 * Armor Status HUD: lists equipped armor with item icons, an optional display
 * name and a durability bar with remaining percentage.
 */
public class ArmorStatusModule extends Module {

    public static ArmorStatusModule instance;
    public static SliderSetting scale, xPos, yPos;
    public static ButtonSetting durability, showNames, hideEmpty;

    private static final float ROW_H = 20.0f;

    public ArmorStatusModule(int key) {
        super("Armor Status", Category.render, key);
        instance = this;
    }

    public void link() {
        scale = (SliderSetting) ModuleManager.setting(this, "Scale");
        xPos = (SliderSetting) ModuleManager.setting(this, "X");
        yPos = (SliderSetting) ModuleManager.setting(this, "Y");
        durability = (ButtonSetting) ModuleManager.setting(this, "Durability");
        showNames = (ButtonSetting) ModuleManager.setting(this, "Show names");
        hideEmpty = (ButtonSetting) ModuleManager.setting(this, "Hide empty");
    }

    public static void renderHud() {
        if (mc.thePlayer == null || mc.theWorld == null) {
            return;
        }
        ItemStack[] armor = mc.thePlayer.inventory.armorInventory;
        if (armor == null) {
            return;
        }
        boolean dur = durability.isToggled();
        boolean names = showNames.isToggled();
        boolean hide = hideEmpty.isToggled();
        float sc = Math.max(0.25f, Math.min(4.0f, (float) scale.getInput()));
        float px = (float) xPos.getInput();
        float py = (float) yPos.getInput();

        int rows = 0;
        for (int i = 0; i < 4; i++) {
            if (!hide || armor[i] != null) {
                rows++;
            }
        }
        if (rows == 0) {
            return;
        }

        GlStateManager.pushMatrix();
        GlStateManager.translate(px, py, 0.0f);
        GlStateManager.scale(sc, sc, 1.0f);

        float cy = 0.0f;
        for (int i = 3; i >= 0; i--) {
            ItemStack st = armor[i];
            if (st == null && hide) {
                continue;
            }
            if (st != null) {
                RenderUtils.drawItem(st, 0.0f, cy);
            } else {
                RenderUtils.rect(0.0f, cy + 2.0f, 14.0f, cy + 14.0f, 0x55000000);
                RenderUtils.outline(0.0f, cy + 2.0f, 14.0f, cy + 14.0f, 0xFF3A3A3A);
            }
            float tx = 20.0f;
            float ty = cy + 2.0f;
            if (names) {
                String name = st == null ? "-" : st.getDisplayName();
                MoonFonts.TINY.drawString(name, tx, ty, 0xFFDCDCDC);
                ty += 9.0f;
            }
            if (dur && st != null && st.isItemStackDamageable() && st.getMaxDamage() > 0) {
                int max = st.getMaxDamage();
                int remaining = Math.max(0, max - st.getItemDamage());
                float frac = (float) remaining / (float) max;
                int pct = (int) Math.ceil(frac * 100.0f);
                int color = frac > 0.6f ? 0xFF55E06A : (frac > 0.3f ? 0xFFFFD24A : 0xFFFF5555);
                RenderUtils.rect(tx, ty + 4.0f, tx + 34.0f, ty + 6.0f, 0xFF343434);
                if (frac > 0.0f) {
                    RenderUtils.rect(tx, ty + 4.0f, tx + 34.0f * frac, ty + 6.0f, color);
                }
                MoonFonts.TINY.drawString(pct + "%", tx + 38.0f, ty, color);
            }
            cy += ROW_H;
        }

        RenderUtils.resetColor();
        GlStateManager.popMatrix();
    }
}
