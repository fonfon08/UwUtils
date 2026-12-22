package xyz.uwutils.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import xyz.uwutils.backend.RemoteState;
import xyz.uwutils.gui.CategoryComponent;
import xyz.uwutils.gui.ClickGui;
import xyz.uwutils.module.GuiModule;

import java.util.Map;

/** Client-level settings stored on the backend state endpoint, never on disk. */
public final class ClientConfig {
    public static String defaultProfile;

    private ClientConfig() {
    }

    public static void save() {
        JsonObject root = new JsonObject();
        root.addProperty("default_profile", defaultProfile == null ? "" : defaultProfile);
        root.addProperty("save_categories", GuiModule.saveCategoryPositions.isToggled());
        JsonObject categories = new JsonObject();
        if (ClickGui.categories != null) {
            for (CategoryComponent c : ClickGui.categories) {
                categories.addProperty(c.categoryName.name(), c.getX() + "," + c.getY());
            }
        }
        root.add("categories", categories);
        JsonArray friends = new JsonArray();
        for (String friend : Friends.friends) {
            friends.add(new com.google.gson.JsonPrimitive(friend));
        }
        JsonArray enemies = new JsonArray();
        for (String enemy : Friends.enemies) {
            enemies.add(new com.google.gson.JsonPrimitive(enemy));
        }
        root.add("friends", friends);
        root.add("enemies", enemies);
        RemoteState.set("client", root);
        RemoteState.save();
        MoonGlobals.save();
    }

    public static void load() {
        Friends.friends.clear();
        Friends.enemies.clear();
        if (!RemoteState.isLoaded()) {
            return;
        }
        JsonObject root = RemoteState.getObject("client");
        if (root == null) {
            MoonGlobals.load();
            Profiles.loadAll();
            xyz.uwutils.module.minigames.SpeedBuildersModule.loadTimes();
            return;
        }
        defaultProfile = string(root, "default_profile", "");
        if (defaultProfile.isEmpty()) {
            defaultProfile = null;
        }
        boolean saveCategories = bool(root, "save_categories", false);
        GuiModule.saveCategoryPositions.setEnabled(saveCategories);
        GuiModule.saveCategoryPositions.updateLabel();
        if (saveCategories && root.has("categories") && root.get("categories").isJsonObject()) {
            JsonObject categories = root.getAsJsonObject("categories");
            if (ClickGui.categories != null) {
                for (Map.Entry<String, JsonElement> entry : categories.entrySet()) {
                    if (!entry.getValue().isJsonPrimitive()) {
                        continue;
                    }
                    String[] xy = entry.getValue().getAsString().split(",");
                    if (xy.length != 2) {
                        continue;
                    }
                    try {
                        float x = Float.parseFloat(xy[0]);
                        float y = Float.parseFloat(xy[1]);
                        for (CategoryComponent c : ClickGui.categories) {
                            if (c.categoryName.name().equals(entry.getKey())) {
                                c.setX(x);
                                c.setY(y);
                                break;
                            }
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        readList(root, "friends", Friends.friends);
        readList(root, "enemies", Friends.enemies);
        MoonGlobals.load();
        Profiles.loadAll();
        xyz.uwutils.module.minigames.SpeedBuildersModule.loadTimes();
    }

    private static void readList(JsonObject root, String key, java.util.Collection<String> out) {
        if (!root.has(key) || !root.get(key).isJsonArray()) {
            return;
        }
        for (JsonElement element : root.getAsJsonArray(key)) {
            if (element.isJsonPrimitive()) {
                String value = element.getAsString();
                if (!value.isEmpty()) {
                    out.add(value);
                }
            }
        }
    }

    private static String string(JsonObject root, String key, String fallback) {
        try {
            if (root.has(key) && root.get(key).isJsonPrimitive()) {
                return root.get(key).getAsString();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private static boolean bool(JsonObject root, String key, boolean fallback) {
        try {
            if (root.has(key) && root.get(key).isJsonPrimitive()) {
                return root.get(key).getAsBoolean();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }
}
