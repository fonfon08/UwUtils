package net.minecraftforge.fml.relauncher;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Stub reflection helpers. findField walks the class hierarchy trying each
 * candidate name, matching forge semantics: first declared match wins, failure
 * throws RuntimeException so class initialisers fail loudly instead of
 * silently nulling.
 */
public class ReflectionHelper {
    public ReflectionHelper() {
    }

    public static Field findField(Class<?> classToAccess, String... fieldNames) {
        RuntimeException error = new RuntimeException(
                "Unable to find field, searched: " + String.join(", ", fieldNames));
        String[] candidates = xyz.uwutils.runtime.ReflectNames.expand(
                classToAccess, fieldNames);
        for (Class<?> type = classToAccess; type != null && type != Object.class;
             type = type.getSuperclass()) {
            for (String name : candidates) {
                try {
                    Field field = type.getDeclaredField(name);
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException ignored) {
                    // try the next candidate name
                }
            }
        }
        throw error;
    }

    public static Field findField(Class<?> classToAccess, int fieldIndex) {
        Field[] fields = classToAccess.getDeclaredFields();
        if (fieldIndex < 0 || fieldIndex >= fields.length) {
            throw new RuntimeException("field index " + fieldIndex + " out of bounds");
        }
        fields[fieldIndex].setAccessible(true);
        return fields[fieldIndex];
    }

    @SuppressWarnings("unchecked")
    public static <T, E> T getPrivateValue(Class<? super E> classToAccess, E instance,
                                           String... fieldNames) {
        try {
            return (T) findField(classToAccess, fieldNames).get(instance);
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    @SuppressWarnings("unchecked")
    public static <T, E> T getPrivateValue(Class<? super E> classToAccess, E instance,
                                           int fieldIndex) {
        try {
            return (T) findField(classToAccess, fieldIndex).get(instance);
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    public static <T, E> void setPrivateValue(Class<? super T> classToAccess, T instance,
                                              E value, String... fieldNames) {
        try {
            findField(classToAccess, fieldNames).set(instance, value);
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    public static <T, E> void setPrivateValue(Class<? super T> classToAccess, T instance,
                                              E value, int fieldIndex) {
        try {
            findField(classToAccess, fieldIndex).set(instance, value);
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    public static <E> Method findMethod(Class<? super E> classToAccess, E instance,
                                        String[] methodNames, Class<?>... parameterTypes) {
        String[] candidates = xyz.uwutils.runtime.ReflectNames.expand(
                classToAccess, methodNames);
        for (Class<?> type = classToAccess; type != null && type != Object.class;
             type = type.getSuperclass()) {
            for (String name : candidates) {
                try {
                    Method method = type.getDeclaredMethod(name, parameterTypes);
                    method.setAccessible(true);
                    return method;
                } catch (NoSuchMethodException ignored) {
                    // try the next candidate name
                }
            }
        }
        throw new RuntimeException("Unable to find method, searched: "
                + String.join(", ", methodNames));
    }
}
