package xyz.uwutils.gui.moon;

/**
 * Frame-eased value used for hovers, toggles and panel fades.
 * Mirrors the moon client's {@code ada} lerper: value walks toward target at a fixed rate.
 */
public final class MoonAnim {

    private float value;
    private float target;
    private float speed;

    public MoonAnim(float initial, float speed) {
        this.value = this.target = initial;
        this.speed = speed;
    }

    public float get() {
        return value;
    }

    public float target() {
        return target;
    }

    public void set(float v) {
        this.value = this.target = v;
    }

    public void to(float v) {
        this.target = v;
    }

    public void update() {
        value += (target - value) * speed;

        if (Math.abs(target - value) < 0.001F) {
            value = target;
        }
    }

    public boolean settled() {
        return Math.abs(target - value) < 0.001F;
    }
}
