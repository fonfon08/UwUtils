package xyz.uwutils.gui.moon;

/**
 * Time based eased value, ported from the moon client's {@code adc}.
 * A change starts a fresh tween from the current value; progress is eased.
 */
public final class MoonTimed {

    private final long duration;
    private final Ease ease;
    private float from;
    private float to;
    private float value;
    private long started;

    public MoonTimed(float initial, long duration, Ease ease) {
        this.duration = Math.max(1L, duration);
        this.ease = ease;
        this.from = this.to = this.value = initial;
        this.started = System.currentTimeMillis() - this.duration;
    }

    public float get() {
        return value;
    }

    public float target() {
        return to;
    }

    public void update() {
        float t = (System.currentTimeMillis() - started) / (float) duration;

        if (t >= 1.0F) {
            value = to;
            return;
        }

        if (t < 0.0F) {
            t = 0.0F;
        }

        value = from + (to - from) * ease.apply(t);
    }

    public void to(float target) {
        if (Math.abs(target - to) < 0.0001F) {
            return;
        }

        float current = value;
        this.from = current;
        this.to = target;
        this.started = System.currentTimeMillis();
    }

    public void snap(float v) {
        this.from = this.to = this.value = v;
        this.started = System.currentTimeMillis() - duration;
    }

    public boolean settled() {
        return Math.abs(to - value) < 0.001F;
    }

    public boolean finished() {
        return System.currentTimeMillis() - started >= duration;
    }

    public enum Ease {
        LINEAR {
            @Override
            public float apply(float t) {
                return t;
            }
        },
        OUT_CUBIC {
            @Override
            public float apply(float t) {
                float f = 1.0F - t;
                return 1.0F - f * f * f;
            }
        },
        IN_OUT_CUBIC {
            @Override
            public float apply(float t) {
                return t < 0.5F ? 4.0F * t * t * t : 1.0F - (float) Math.pow(-2.0F * t + 2.0F, 3.0F) / 2.0F;
            }
        },
        OUT_QUART {
            @Override
            public float apply(float t) {
                float f = 1.0F - t;
                return 1.0F - f * f * f * f;
            }
        },
        IN_SINE_OUT {
            @Override
            public float apply(float t) {
                return -(float) (Math.cos(Math.PI * t) - 1.0F) / 2.0F;
            }
        };

        public abstract float apply(float t);
    }
}
