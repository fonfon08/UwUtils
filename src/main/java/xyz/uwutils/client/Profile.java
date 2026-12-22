package xyz.uwutils.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonWriter;
import xyz.uwutils.backend.RemoteState;
import xyz.uwutils.gui.InfoHudEditor;
import xyz.uwutils.gui.moon.MoonScreen;
import xyz.uwutils.module.HudModule;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.ProfileManagerModule;
import xyz.uwutils.module.ScriptManagerModule;
import xyz.uwutils.module.SettingsModule;
import xyz.uwutils.module.movement.SprintModule;
import xyz.uwutils.module.render.TargetHudModule;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.Setting;
import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.property.Property;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A named module configuration stored in backend state under "profiles". */
public class Profile {
    private static final List<Property<?>> GUI_PROPERTIES = Arrays.<Property<?>>asList(
            MoonScreen.colorProperty, MoonScreen.soundThemeProperty, MoonScreen.soundVolumeProperty);

    public String name;
    public String path;

    public Profile(String name, String path) {
        this.set(name, path);
    }

    public void set(String name, String path) {
        this.name = name;
        this.path = path;
    }

    private static JsonObject profilesRoot() {
        JsonObject root = RemoteState.getObject("profiles");
        if (root == null) {
            root = new JsonObject();
            RemoteState.root().add("profiles", root);
        }
        return root;
    }

    private JsonObject entry() {
        JsonObject root = profilesRoot();
        if (!root.has(this.name) || !root.get(this.name).isJsonObject()) {
            return null;
        }
        return root.getAsJsonObject(this.name);
    }

    public boolean load() {
        JsonObject root = entry();
        if (root == null) {
            return false;
        }
        Profiles.current = null;
        Profiles.modified = false;
        ChatCommands.panic();
        try {
            if (root.has("modules") && root.get("modules").isJsonArray()) {
                JsonArray arr = root.getAsJsonArray("modules");
                for (JsonElement e : arr) {
                    if (!e.isJsonObject()) {
                        continue;
                    }
                    JsonObject o = e.getAsJsonObject();
                    String name = string(o, "name");
                    for (Module m : new ArrayList<Module>(ModuleManager.modules)) {
                        if (!m.saveName().equals(name)) continue;
                        Boolean enabled = bool(o, "enabled");
                        m.setBind(integer(o, "keybind"));
                        Boolean hidden = bool(o, "hidden");
                        if (hidden != null) {
                            m.hidden = hidden;
                        }
                        if (m == ModuleManager.hud) {
                            Integer x = integerOrNull(o, "posX");
                            Integer y = integerOrNull(o, "posY");
                            if (x != null) HudModule.posX = x;
                            if (y != null) HudModule.posY = y;
                        } else if (m == ModuleManager.get("TargetHUD")) {
                            Integer x = integerOrNull(o, "posX");
                            Integer y = integerOrNull(o, "posY");
                            if (x != null) TargetHudModule.offsetX = x;
                            if (y != null) TargetHudModule.offsetY = y;
                        } else if (m == ModuleManager.get("Stats Overlay")) {
                            Integer x = integerOrNull(o, "posX");
                            Integer y = integerOrNull(o, "posY");
                            if (x != null) xyz.uwutils.module.render.StatsOverlayModule.offsetX = x;
                            if (y != null) xyz.uwutils.module.render.StatsOverlayModule.offsetY = y;
                        } else if (m == ModuleManager.settings) {
                            Integer x = integerOrNull(o, "posX");
                            Integer y = integerOrNull(o, "posY");
                            if (x != null) InfoHudEditor.hudX = x;
                            if (y != null) InfoHudEditor.hudY = y;
                        } else if (m == ModuleManager.get("Sprint")) {
                            Integer x = integerOrNull(o, "posX");
                            Integer y = integerOrNull(o, "posY");
                            if (x != null) SprintModule.posX = x;
                            if (y != null) SprintModule.posY = y;
                            String text = string(o, "text");
                            if (!text.isEmpty()) {
                                SprintModule.setText(text);
                            }
                        } else if (m == ModuleManager.get("Name Hider")) {
                            String cname = string(o, "cname");
                            if (!cname.isEmpty()) {
                                ChatCommands.nameHiderRaw = cname;
                                ChatCommands.nameHider = Chat.color(cname);
                            }
                        }
                        for (Setting s : m.getSettings()) {
                            if (s instanceof SliderSetting) {
                                Double d = number(o, s.getName());
                                if (d != null) {
                                    SliderSetting slider = (SliderSetting) s;
                                    if (!slider.isMode()) {
                                        slider.setValueRaw(d);
                                    } else {
                                        slider.setValue(d);
                                    }
                                }
                            } else if (s instanceof ButtonSetting) {
                                Boolean b = bool(o, s.getName());
                                if (b != null) {
                                    ButtonSetting button = (ButtonSetting) s;
                                    button.set(b);
                                    m.guiButtonToggled(button);
                                }
                            }
                        }
                        if (m == ModuleManager.hud && o.has("moon") && o.get("moon").isJsonObject()) {
                            PropertyIO.apply(o.getAsJsonObject("moon"), m.getElements());
                        }
                        m.guiUpdate();
                        if (enabled != null && enabled && !m.isEnabled() && !SettingsModule.disableModulesOnLoad.isToggled()
                                && m != ModuleManager.commandLine) {
                            m.enable();
                        }
                        break;
                    }
                }
            }
            if (root.has("GUI") && root.get("GUI").isJsonObject()) {
                PropertyIO.apply(root.getAsJsonObject("GUI"), GUI_PROPERTIES);
            }
            Profiles.current = this;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public int keybind() {
        JsonObject root = entry();
        return root == null ? 0 : integer(root, "keybind");
    }

    /** Current module state as config JSON, without touching the store. Empty on failure. */
    public String serialize() {
        try {
            StringWriter sink = new StringWriter();
            try (JsonWriter w = new JsonWriter(sink)) {
                w.setIndent("    ");
                w.beginObject();
                Module self = Profiles.profiles.get(this);
                w.name("keybind").value(self == null ? 0L : (long) self.getKeycode());
                w.name("modules");
                w.beginArray();
                for (Module m : ModuleManager.modules) {
                    if (m.isProfile() || m instanceof ProfileManagerModule || m instanceof ScriptManagerModule) continue;
                    w.beginObject();
                    w.name("name").value(m.saveName());
                    w.name("enabled").value(m.isEnabled());
                    w.name("hidden").value(m.isHidden());
                    w.name("keybind").value((long) m.getKeycode());
                    if (m == ModuleManager.hud) {
                        w.name("posX").value((long) HudModule.posX);
                        w.name("posY").value((long) HudModule.posY);
                    } else if (m == ModuleManager.get("TargetHUD")) {
                        w.name("posX").value((long) TargetHudModule.offsetX);
                        w.name("posY").value((long) TargetHudModule.offsetY);
                    } else if (m == ModuleManager.get("Stats Overlay")) {
                        w.name("posX").value((long) xyz.uwutils.module.render.StatsOverlayModule.offsetX);
                        w.name("posY").value((long) xyz.uwutils.module.render.StatsOverlayModule.offsetY);
                    } else if (m == ModuleManager.settings) {
                        w.name("posX").value((long) InfoHudEditor.hudX);
                        w.name("posY").value((long) InfoHudEditor.hudY);
                    } else if (m == ModuleManager.get("Sprint")) {
                        w.name("posX").value((long) SprintModule.posX);
                        w.name("posY").value((long) SprintModule.posY);
                        w.name("text").value(SprintModule.storedText());
                    } else if (m == ModuleManager.get("Name Hider")) {
                        w.name("cname").value(ChatCommands.nameHiderRaw);
                    }
                    for (Setting s : m.getSettings()) {
                        if (!s.saved) continue;
                        if (s instanceof SliderSetting) {
                            w.name(s.getName()).value(((SliderSetting) s).getInput());
                        } else if (s instanceof ButtonSetting) {
                            w.name(s.getName()).value(((ButtonSetting) s).isToggled());
                        }
                    }
                    if (m == ModuleManager.hud) {
                        w.name("moon");
                        PropertyIO.writeObject(w, m.getElements());
                    }
                    w.endObject();
                }
                w.endArray();
                w.name("GUI");
                PropertyIO.writeObject(w, GUI_PROPERTIES);
                w.endObject();
            }
            return sink.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public boolean save() {
        try {
            String json = serialize();
            if (json.isEmpty()) {
                return false;
            }
            JsonElement parsed = new JsonParser().parse(json);
            if (parsed == null || !parsed.isJsonObject()) {
                return false;
            }
            profilesRoot().add(this.name, parsed);
            RemoteState.save();
            Profiles.current = this;
            Profiles.modified = false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String string(JsonObject o, String k) {
        try {
            return o.get(k).getAsString();
        } catch (Exception e) {
            return "";
        }
    }

    private static Boolean bool(JsonObject o, String k) {
        try {
            return o.get(k).getAsBoolean();
        } catch (Exception e) {
            return null;
        }
    }

    private static int integer(JsonObject o, String k) {
        try {
            return o.get(k).getAsInt();
        } catch (Exception e) {
            return 0;
        }
    }

    private static Integer integerOrNull(JsonObject o, String k) {
        try {
            return o.get(k).getAsInt();
        } catch (Exception e) {
            return null;
        }
    }

    private static Double number(JsonObject o, String k) {
        try {
            return o.get(k).getAsDouble();
        } catch (Exception e) {
            return null;
        }
    }
}
