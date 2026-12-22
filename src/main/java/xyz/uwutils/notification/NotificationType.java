package xyz.uwutils.notification;

import java.awt.*;

public enum NotificationType {
    SUCCESS(new Color(0x8fd6b4).getRGB()),
    INFO(new Color(0xa5b4fc).getRGB()),
    WARNING(new Color(0xe8c98a).getRGB()),
    ERROR(new Color(0xf08ca5).getRGB());

    private final int color;

    NotificationType(int color) {
        this.color = color;
    }

    public int getColor() {
        return color;
    }
}
