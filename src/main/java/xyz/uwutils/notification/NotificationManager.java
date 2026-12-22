package xyz.uwutils.notification;

import net.minecraft.client.gui.ScaledResolution;
import xyz.uwutils.util.render.LockedResolution;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class NotificationManager {

    private final List<Notification> notifications = new ArrayList<Notification>();

    public void render(ScaledResolution scaledResolution,
                       LockedResolution lockedResolution,
                       boolean inGame,
                       int yOffset) {
        int index = 1;
        Iterator<Notification> iterator = notifications.iterator();
        while (iterator.hasNext()) {
            Notification notification = iterator.next();
            if (notification.isDead()) {
                iterator.remove();
                continue;
            }
            notification.render(lockedResolution, scaledResolution, index++, yOffset);
        }
    }

    public void add(Notification notification) {
        notifications.add(notification);
    }

    public void clear() {
        notifications.clear();
    }
}
