package xyz.uwutils.property.impl;

import xyz.uwutils.property.Property;

import java.util.function.Supplier;

/** String-backed choice property used by OpenB4 mode sliders. */
public class StringEnumProperty extends Property<String> {

    private final String[] values;

    public StringEnumProperty(String label, String value, Supplier<Boolean> dependency, String[] values) {
        super(label, value, dependency);
        this.values = values == null ? new String[0] : values;
    }

    public StringEnumProperty(String label, String value, String[] values) {
        this(label, value, () -> true, values);
    }

    public String[] getValues() {
        return values;
    }

    public int indexOf(String value) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(value)) {
                return i;
            }
        }
        return -1;
    }

    public void setValue(int index) {
        if (index >= 0 && index < values.length) {
            setValue(values[index]);
        }
    }
}
