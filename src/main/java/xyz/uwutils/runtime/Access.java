package xyz.uwutils.runtime;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.util.Timer;

/**
 * Member access that works both under Forge mixin accessors and after runtime
 * injection, where generated accessor implementations do not exist.
 * Names are resolved SRG first, then MCP, and cached for the process lifetime.
 */
public final class Access {
    private static final Field SERVER_SPRINT_STATE = field(EntityPlayerSP.class, "field_175171_bO", "serverSprintState");
    private static final Field SERVER_SNEAK_STATE = field(EntityPlayerSP.class, "field_175170_bN", "serverSneakState");
    private static final Field LAST_REPORTED_POS_X = field(EntityPlayerSP.class, "field_175172_bI", "lastReportedPosX");
    private static final Field LAST_REPORTED_POS_Y = field(EntityPlayerSP.class, "field_175166_bJ", "lastReportedPosY");
    private static final Field LAST_REPORTED_POS_Z = field(EntityPlayerSP.class, "field_175167_bK", "lastReportedPosZ");
    private static final Field LAST_REPORTED_YAW = field(EntityPlayerSP.class, "field_175164_bL", "lastReportedYaw");
    private static final Field LAST_REPORTED_PITCH = field(EntityPlayerSP.class, "field_175165_bM", "lastReportedPitch");
    private static final Field POSITION_UPDATE_TICKS = field(EntityPlayerSP.class, "field_175168_bP", "positionUpdateTicks");
    private static final Field SPRINT_TOGGLE_TIMER = field(EntityPlayerSP.class, "field_71156_d", "sprintToggleTimer");

    private static final Field MINECRAFT_TIMER = field(Minecraft.class, "field_71428_T", "timer");
    private static final Method CLICK_MOUSE = method(Minecraft.class, new String[]{"func_147116_af", "clickMouse"});
    private static final Method RIGHT_CLICK_MOUSE = method(Minecraft.class, new String[]{"func_147121_ag", "rightClickMouse"});
    private static final Method SYNC_CURRENT_PLAY_ITEM = method(PlayerControllerMP.class,
            new String[]{"func_78750_j", "syncCurrentPlayItem"});

    private Access() {
    }

    public static boolean getServerSprintState(EntityPlayerSP player) {
        try {
            return SERVER_SPRINT_STATE.getBoolean(player);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static void setServerSprintState(EntityPlayerSP player, boolean value) {
        try {
            SERVER_SPRINT_STATE.setBoolean(player, value);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static boolean getServerSneakState(EntityPlayerSP player) {
        try {
            return SERVER_SNEAK_STATE.getBoolean(player);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static void setServerSneakState(EntityPlayerSP player, boolean value) {
        try {
            SERVER_SNEAK_STATE.setBoolean(player, value);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static double getLastReportedPosX(EntityPlayerSP player) {
        try {
            return LAST_REPORTED_POS_X.getDouble(player);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static void setLastReportedPosX(EntityPlayerSP player, double value) {
        try {
            LAST_REPORTED_POS_X.setDouble(player, value);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static double getLastReportedPosY(EntityPlayerSP player) {
        try {
            return LAST_REPORTED_POS_Y.getDouble(player);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static void setLastReportedPosY(EntityPlayerSP player, double value) {
        try {
            LAST_REPORTED_POS_Y.setDouble(player, value);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static double getLastReportedPosZ(EntityPlayerSP player) {
        try {
            return LAST_REPORTED_POS_Z.getDouble(player);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static void setLastReportedPosZ(EntityPlayerSP player, double value) {
        try {
            LAST_REPORTED_POS_Z.setDouble(player, value);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static float getLastReportedYaw(EntityPlayerSP player) {
        try {
            return LAST_REPORTED_YAW.getFloat(player);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static void setLastReportedYaw(EntityPlayerSP player, float value) {
        try {
            LAST_REPORTED_YAW.setFloat(player, value);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static float getLastReportedPitch(EntityPlayerSP player) {
        try {
            return LAST_REPORTED_PITCH.getFloat(player);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static void setLastReportedPitch(EntityPlayerSP player, float value) {
        try {
            LAST_REPORTED_PITCH.setFloat(player, value);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static int getPositionUpdateTicks(EntityPlayerSP player) {
        try {
            return POSITION_UPDATE_TICKS.getInt(player);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static void setPositionUpdateTicks(EntityPlayerSP player, int value) {
        try {
            POSITION_UPDATE_TICKS.setInt(player, value);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static void setSprintToggleTimer(EntityPlayerSP player, int value) {
        try {
            SPRINT_TOGGLE_TIMER.setInt(player, value);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static Timer getTimer() {
        try {
            return (Timer) MINECRAFT_TIMER.get(Minecraft.getMinecraft());
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static void clickMouse() {
        invokeVoid(CLICK_MOUSE, Minecraft.getMinecraft());
    }

    public static void rightClickMouse() {
        invokeVoid(RIGHT_CLICK_MOUSE, Minecraft.getMinecraft());
    }

    public static void syncCurrentPlayItem(PlayerControllerMP controller) {
        invokeVoid(SYNC_CURRENT_PLAY_ITEM, controller);
    }

    private static void invokeVoid(Method method, Object target) {
        try {
            method.invoke(target);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static Field field(Class<?> owner, String... names) {
        String[] candidates = xyz.uwutils.runtime.ReflectNames.expand(owner, names);
        for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
            for (String name : candidates) {
                try {
                    Field field = type.getDeclaredField(name);
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException ignored) {
                }
            }
        }
        throw new IllegalStateException("Missing field " + java.util.Arrays.toString(names) + " on " + owner.getName());
    }

    private static Method method(Class<?> owner, String[] names, Class<?>... parameters) {
        String[] candidates = xyz.uwutils.runtime.ReflectNames.expand(owner, names);
        for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
            for (String name : candidates) {
                try {
                    Method method = type.getDeclaredMethod(name, parameters);
                    method.setAccessible(true);
                    return method;
                } catch (NoSuchMethodException ignored) {
                }
            }
        }
        throw new IllegalStateException("Missing method " + java.util.Arrays.toString(names) + " on " + owner.getName());
    }
}
