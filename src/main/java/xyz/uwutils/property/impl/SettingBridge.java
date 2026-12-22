package xyz.uwutils.property.impl;

import xyz.uwutils.module.Module;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.Setting;
import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.property.Property;

/** Adapts OpenB4 module settings to uwutils properties so MoonSettingRow can draw them. */
public final class SettingBridge {

    private SettingBridge() {
    }

    public static Property<?> from(Module module, Setting setting) {
        if (setting instanceof ButtonSetting) {
            return new ButtonProperty(module, (ButtonSetting) setting);
        }
        if (setting instanceof SliderSetting) {
            SliderSetting slider = (SliderSetting) setting;
            if (slider.isMode()) {
                return new ModeProperty(module, slider);
            }
            return new SliderProperty(module, slider);
        }
        return null;
    }

    private static Representation representation(SliderSetting setting) {
        if (setting.suffix != null && setting.suffix.contains("%")) {
            return Representation.PERCENTAGE;
        }
        return Representation.DOUBLE;
    }

    public static final class ButtonProperty extends Property<Boolean> {
        private final Module module;
        private final ButtonSetting setting;

        ButtonProperty(Module module, ButtonSetting setting) {
            super(setting.getName(), Boolean.valueOf(setting.isToggled()), () -> true);
            this.module = module;
            this.setting = setting;
        }

        @Override
        public Boolean getValue() {
            return setting.isMethodButton() ? Boolean.FALSE : Boolean.valueOf(setting.isToggled());
        }

        @Override
        public void setValue(Boolean value) {
            if (setting.isMethodButton()) {
                setting.toggle();
                module.guiButtonToggled(setting);
                fireChange(Boolean.FALSE, Boolean.TRUE);
                return;
            }
            boolean old = setting.isToggled();
            boolean next = value != null && value.booleanValue();
            if (old == next) {
                return;
            }
            setting.toggle();
            module.guiButtonToggled(setting);
            module.guiUpdate();
            fireChange(Boolean.valueOf(old), Boolean.valueOf(next));
        }
    }

    public static final class SliderProperty extends DoubleProperty {
        private final Module module;
        private final SliderSetting setting;

        SliderProperty(Module module, SliderSetting setting) {
            super(setting.getName(), setting.getInput(), () -> true,
                    setting.getMin(), setting.getMax(),
                    setting.interval > 0.0 ? setting.interval : 0.0,
                    representation(setting));
            this.module = module;
            this.setting = setting;
        }

        @Override
        public Double getValue() {
            return setting.getInput();
        }

        @Override
        public void setValue(Double value) {
            if (value == null) {
                return;
            }
            double old = setting.getInput();
            double clamped = Math.max(setting.getMin(), Math.min(setting.getMax(), value.doubleValue()));
            if (old == clamped) {
                return;
            }
            setting.setValue(clamped);
            module.guiUpdate();
            fireChange(old, setting.getInput());
        }
    }

    public static final class ModeProperty extends StringEnumProperty {
        private final Module module;
        private final SliderSetting setting;

        ModeProperty(Module module, SliderSetting setting) {
            super(setting.getName(), current(setting), () -> true,
                    setting.options == null ? new String[0] : setting.options);
            this.module = module;
            this.setting = setting;
        }

        private static String current(SliderSetting setting) {
            if (setting.options == null) {
                return "";
            }
            int index = (int) setting.getInput();
            if (index < 0 || index >= setting.options.length) {
                return "";
            }
            return setting.options[index];
        }

        @Override
        public String getValue() {
            return current(setting);
        }

        @Override
        public void setValue(String value) {
            if (value == null) {
                return;
            }
            String old = getValue();
            if (old.equals(value)) {
                return;
            }
            int index = indexOf(value);
            if (index < 0) {
                return;
            }
            setting.setValue(index);
            module.guiUpdate();
            fireChange(old, value);
        }
    }
}
