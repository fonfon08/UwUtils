package xyz.uwutils.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonWriter;
import xyz.uwutils.backend.RemoteState;
import xyz.uwutils.gui.moon.MoonHud;
import xyz.uwutils.gui.moon.MoonScreen;
import xyz.uwutils.property.Property;
import xyz.uwutils.util.Theme;

import java.io.StringWriter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persists uwutils appearance, HUD properties, and ClickGUI panel layout in backend state. */
public final class MoonGlobals {

    private static final List<Property<?>> GUI_PROPERTIES = Arrays.<Property<?>>asList(
            MoonScreen.colorProperty, Theme.COLOR, Theme.GRADIENT, Theme.COLOR_2,
            MoonScreen.soundThemeProperty, MoonScreen.soundVolumeProperty);

    private static final Map<String, PanelState> PANELS = new LinkedHashMap<>();

    private MoonGlobals() {
    }

    public static final class PanelState {
        public float x;
        public float y;
        public boolean collapsed;
        public boolean moved;
    }

    public static Map<String, PanelState> panels() {
        return PANELS;
    }

    public static void save() {
        MoonScreen screen = MoonScreen.getInstance();
        if (screen != null) {
            Map<String, PanelState> current = new LinkedHashMap<>();
            screen.collectPanelLayouts(current);
            PANELS.clear();
            PANELS.putAll(current);
        }
        if (!RemoteState.isLoaded()) {
            return;
        }
        try {
            StringWriter sink = new StringWriter();
            JsonWriter w = new JsonWriter(sink);
            w.setIndent("    ");
            w.beginObject();
            w.name("hud");
            PropertyIO.writeObject(w, MoonHud.elements());
            w.name("gui");
            PropertyIO.writeObject(w, GUI_PROPERTIES);
            w.name("panels");
            w.beginObject();
            for (Map.Entry<String, PanelState> entry : PANELS.entrySet()) {
                PanelState state = entry.getValue();
                w.name(entry.getKey());
                w.beginObject();
                w.name("x").value((double) state.x);
                w.name("y").value((double) state.y);
                w.name("collapsed").value(state.collapsed);
                w.name("moved").value(state.moved);
                w.endObject();
            }
            w.endObject();
            w.endObject();
            w.flush();
            JsonElement parsed = new JsonParser().parse(sink.toString());
            if (parsed != null && parsed.isJsonObject()) {
                RemoteState.set("moon", parsed);
                RemoteState.save();
            }
        } catch (Exception ignored) {
        }
    }

    public static void load() {
        if (!RemoteState.isLoaded()) {
            return;
        }
        JsonObject root = RemoteState.getObject("moon");
        if (root == null) {
            return;
        }
        try {
            if (root.has("hud") && root.get("hud").isJsonObject()) {
                PropertyIO.apply(root.getAsJsonObject("hud"), MoonHud.elements());
            }
            if (root.has("gui") && root.get("gui").isJsonObject()) {
                PropertyIO.apply(root.getAsJsonObject("gui"), GUI_PROPERTIES);
            }

            Map<String, PanelState> loaded = new LinkedHashMap<>();
            if (root.has("panels") && root.get("panels").isJsonObject()) {
                JsonObject panels = root.getAsJsonObject("panels");
                for (Map.Entry<String, JsonElement> entry : panels.entrySet()) {
                    if (entry.getValue() == null || !entry.getValue().isJsonObject()) {
                        continue;
                    }
                    JsonObject object = entry.getValue().getAsJsonObject();
                    PanelState state = new PanelState();
                    state.x = floatOf(object, "x", 0.0F);
                    state.y = floatOf(object, "y", 0.0F);
                    state.collapsed = boolOf(object, "collapsed", false);
                    state.moved = boolOf(object, "moved", false);
                    loaded.put(entry.getKey(), state);
                }
            }

            PANELS.clear();
            PANELS.putAll(loaded);
            MoonScreen screen = MoonScreen.getInstance();
            if (screen != null) {
                screen.applyPanelLayouts(PANELS);
            }
        } catch (Exception ignored) {
        }
    }

    private static float floatOf(JsonObject object, String key, float fallback) {
        try {
            if (object.has(key) && object.get(key).isJsonPrimitive()) {
                return object.get(key).getAsFloat();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private static boolean boolOf(JsonObject object, String key, boolean fallback) {
        try {
            if (object.has(key) && object.get(key).isJsonPrimitive()) {
                return object.get(key).getAsBoolean();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }
}
