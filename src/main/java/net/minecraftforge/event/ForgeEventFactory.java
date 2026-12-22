package net.minecraftforge.event;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

/** Stub: onPlayerDestroyItem is the only member this client calls. */
public class ForgeEventFactory {
    public ForgeEventFactory() {
    }

    public static void onPlayerDestroyItem(EntityPlayer player, ItemStack stack) {
        // Real implementation posts PlayerDestroyItemEvent; no subscriber here.
    }
}
