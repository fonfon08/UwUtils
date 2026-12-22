package xyz.uwutils.property;

import xyz.uwutils.module.Module;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public class Property<T> {

    protected final String label;
    protected final Supplier<Boolean> dependency;
    protected final List<ValueChangeListener<T>> valueChangeListeners = new ArrayList<>();
    protected T value;

    public Property(String label, T value, Supplier<Boolean> dependency) {
        this.label = label;
        this.value = value;
        this.dependency = dependency;
    }

    public Property(String label, T value) {
        this(label, value, () -> true);
    }

    public static Property getPropertyLabel(Module module, String name) {
        return module.getElements().stream().filter(property -> name.equalsIgnoreCase(property.getLabel().replaceAll(" ", ""))).findFirst().orElse(null);
    }

    public void addValueChangeListener(ValueChangeListener<T> valueChangeListener) {
        valueChangeListeners.add(valueChangeListener);
    }

    public boolean isAvailable() {
        return dependency.get();
    }

    public String getLabel() {
        return label;
    }

    public T getValue() {
        return value;
    }

    public void setValue(T value) {
        T oldValue = this.value;
        this.value = value;
        if (oldValue != value) {
            fireChange(oldValue, value);
        }
    }

    protected void fireChange(T oldValue, T newValue) {
        for (ValueChangeListener<T> valueChangeListener : valueChangeListeners) {
            valueChangeListener.onValueChange(oldValue, newValue);
        }
    }

    public void callFirstTime() {
        for (ValueChangeListener<T> valueChangeListener : valueChangeListeners)
            valueChangeListener.onValueChange(value, value);
    }

    public Class<?> getType() {
        return value.getClass();
    }
}
