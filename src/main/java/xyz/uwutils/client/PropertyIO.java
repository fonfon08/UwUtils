package xyz.uwutils.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonWriter;
import xyz.uwutils.property.Property;
import xyz.uwutils.property.impl.DoubleProperty;
import xyz.uwutils.property.impl.EnumProperty;
import xyz.uwutils.property.impl.MultiSelectEnumProperty;
import xyz.uwutils.property.impl.StringEnumProperty;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** JSON persistence for uwutils properties, mirroring Corvus Module.save/load. */
public final class PropertyIO {

    private PropertyIO() {
    }

    public static void writeAll(JsonWriter w, List<Property<?>> properties) throws IOException {
        for (Property<?> property : properties) {
            write(w, property);
        }
    }

    public static void writeObject(JsonWriter w, List<Property<?>> properties) throws IOException {
        w.beginObject();
        writeAll(w, properties);
        w.endObject();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void write(JsonWriter w, Property<?> property) throws IOException {
        Object value = property.getValue();
        if (value == null) {
            return;
        }
        if (property instanceof MultiSelectEnumProperty) {
            w.name(property.getLabel());
            w.beginArray();
            for (Object selected : (List<?>) ((MultiSelectEnumProperty) property).getValue()) {
                w.value(((Enum<?>) selected).name());
            }
            w.endArray();
            return;
        }
        if (value instanceof Enum) {
            w.name(property.getLabel()).value(((Enum<?>) value).name());
            return;
        }
        if (value instanceof Boolean) {
            w.name(property.getLabel()).value(((Boolean) value).booleanValue());
        } else if (value instanceof Integer) {
            w.name(property.getLabel()).value(((Integer) value).longValue());
        } else if (value instanceof Long) {
            w.name(property.getLabel()).value(((Long) value).longValue());
        } else if (value instanceof Double) {
            w.name(property.getLabel()).value(((Double) value).doubleValue());
        } else if (value instanceof Float) {
            w.name(property.getLabel()).value(((Float) value).doubleValue());
        } else if (value instanceof String) {
            w.name(property.getLabel()).value((String) value);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void apply(JsonObject object, List<Property<?>> properties) {
        if (object == null) {
            return;
        }
        for (Property<?> property : properties) {
            JsonElement element = object.get(property.getLabel());
            if (element == null || element.isJsonNull()) {
                continue;
            }
            try {
                if (property instanceof MultiSelectEnumProperty) {
                    MultiSelectEnumProperty multi = (MultiSelectEnumProperty) property;
                    if (!element.isJsonArray()) {
                        continue;
                    }
                    List<Object> selected = new ArrayList<Object>();
                    for (JsonElement item : element.getAsJsonArray()) {
                        if (!item.isJsonPrimitive()) {
                            continue;
                        }
                        String name = item.getAsString();
                        for (Object candidate : multi.getValues()) {
                            if (((Enum<?>) candidate).name().equalsIgnoreCase(name)) {
                                selected.add(candidate);
                                break;
                            }
                        }
                    }
                    ((Property) property).setValue(selected);
                } else if (property instanceof EnumProperty) {
                    EnumProperty enumProperty = (EnumProperty) property;
                    String name = element.getAsString();
                    for (Object candidate : enumProperty.getValues()) {
                        if (((Enum<?>) candidate).name().equalsIgnoreCase(name)) {
                            enumProperty.setValue((Enum) candidate);
                            break;
                        }
                    }
                } else if (property instanceof StringEnumProperty) {
                    StringEnumProperty stringEnum = (StringEnumProperty) property;
                    String value = element.getAsString();
                    if (stringEnum.indexOf(value) >= 0) {
                        stringEnum.setValue(value);
                    }
                } else if (property instanceof DoubleProperty) {
                    if (element.isJsonPrimitive()) {
                        ((DoubleProperty) property).setValue(element.getAsDouble());
                    }
                } else if (element.isJsonPrimitive()) {
                    Object current = property.getValue();
                    if (current instanceof Boolean) {
                        ((Property<Boolean>) property).setValue(element.getAsBoolean());
                    } else if (current instanceof Integer) {
                        ((Property<Integer>) property).setValue(element.getAsInt());
                    } else if (current instanceof Double) {
                        ((Property<Double>) property).setValue(element.getAsDouble());
                    } else if (current instanceof String) {
                        ((Property<String>) property).setValue(element.getAsString());
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }
}
