package net.minecraftforge.client.event;

import net.minecraftforge.fml.common.eventhandler.Event;

public class MouseEvent extends Event {
    public final int x;
    public final int y;
    public final int dx;
    public final int dy;
    public final int dwheel;
    public final int button;
    public final boolean buttonstate;
    public final long nanoseconds;

    public MouseEvent() {
        this(0, 0, 0, 0, 0, 0, false, 0L);
    }

    public MouseEvent(int x, int y, int dx, int dy, int dwheel, int button,
                      boolean buttonstate, long nanoseconds) {
        this.x = x;
        this.y = y;
        this.dx = dx;
        this.dy = dy;
        this.dwheel = dwheel;
        this.button = button;
        this.buttonstate = buttonstate;
        this.nanoseconds = nanoseconds;
    }
}
