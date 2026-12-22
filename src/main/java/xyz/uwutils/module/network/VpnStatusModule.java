package xyz.uwutils.module.network;

import xyz.uwutils.client.Chat;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;

public class VpnStatusModule extends Module {
    public VpnStatusModule(int key) {
        super("VPN Status", Category.network, key);
    }

    @Override
    public boolean canBeEnabled() {
        Chat.moduleMessage(this, "&cThere was an error, try relaunching.");
        return false;
    }
}
