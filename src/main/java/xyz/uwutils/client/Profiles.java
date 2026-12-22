package xyz.uwutils.client;

import com.google.gson.JsonObject;
import xyz.uwutils.backend.RemoteState;
import xyz.uwutils.gui.CategoryComponent;
import xyz.uwutils.gui.ClickGui;
import xyz.uwutils.gui.Component;
import xyz.uwutils.gui.Console;
import xyz.uwutils.gui.ModuleComponent;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Profiles live in backend state under "profiles"; nothing is written to disk. */
public final class Profiles {
    public static Profile current;
    public static final HashMap<Profile, Module> profiles = new HashMap<Profile, Module>();
    public static boolean modified;
    public static final String MANAGER_NAME = "Manager";
    public static final String EXT = ".json";
    public static final int MAX_NAME_LENGTH = 32;

    private Profiles() {
    }

    private static JsonObject store() {
        JsonObject root = RemoteState.getObject("profiles");
        if (root == null) {
            root = new JsonObject();
            RemoteState.root().add("profiles", root);
        }
        return root;
    }

    public static void markModified() {
        if (current != null) {
            modified = true;
        }
    }

    public static void list() {
        Console.print("&aAvailable profiles:", 1);
        if (profiles.isEmpty()) {
            Console.print("None", 0);
            return;
        }
        int n = 0;
        for (Profile p : profiles.keySet()) {
            Console.print(++n + ". " + p.name, 0);
        }
    }

    public static void loadAll() {
        current = null;
        modified = false;
        Iterator<Map.Entry<Profile, Module>> it = profiles.entrySet().iterator();
        while (it.hasNext()) {
            remove(it.next().getKey(), false, false);
            it.remove();
        }
        if (!RemoteState.isLoaded()) {
            return;
        }
        JsonObject root = RemoteState.getObject("profiles");
        if (root == null) {
            return;
        }
        List<String> names = new ArrayList<String>();
        for (Map.Entry<String, com.google.gson.JsonElement> entry : root.entrySet()) {
            names.add(entry.getKey());
        }
        for (String name : names) {
            if (!validName(name) || !root.get(name).isJsonObject()) {
                continue;
            }
            Profile existing = null;
            for (Profile p : profiles.keySet()) {
                if (p.name.equalsIgnoreCase(name)) {
                    existing = p;
                    break;
                }
            }
            if (existing != null) {
                continue;
            }
            Profile p = new Profile(name, name);
            add(p, p.keybind());
        }
    }

    public static boolean validName(String s) {
        if (s == null || s.isEmpty() || s.length() > MAX_NAME_LENGTH) {
            return false;
        }
        for (char c : s.toCharArray()) {
            if (!Character.isLetterOrDigit(c) && c != ' ' && c != '_' && c != '-') {
                return false;
            }
        }
        return true;
    }

    public static void loadDefault() {
        if (ClientConfig.defaultProfile == null) {
            return;
        }
        for (Profile p : profiles.keySet()) {
            if (p.name.equals(ClientConfig.defaultProfile)) {
                enable(p, true);
                return;
            }
        }
        ClientConfig.defaultProfile = null;
        ClientConfig.save();
    }

    private static CategoryComponent component() {
        if (ClickGui.categories == null) {
            return null;
        }
        for (CategoryComponent c : ClickGui.categories) {
            if (c.categoryName == Category.profiles) return c;
        }
        return null;
    }

    public static void add(Profile p, int keybind) {
        Module m = new xyz.uwutils.module.ProfileModule(p, keybind);
        profiles.put(p, m);
        CategoryComponent cat = component();
        if (cat != null) {
            cat.addModule(m);
        }
    }

    public static void enable(Profile p, boolean isDefault) {
        if (!p.load()) {
            Chat.print("&cError loading " + (!isDefault ? "" : "default ") + "profile: &b" + p.name);
        } else {
            Chat.print("&7Enabled " + (!isDefault ? "" : "default ") + "profile: &b" + p.name);
        }
    }

    public static void remove(Profile p, boolean remove, boolean backup) {
        if (remove) {
            store().remove(p.name);
            RemoteState.save();
        }
        Module m = !remove ? profiles.get(p) : profiles.remove(p);
        if (m != null) {
            CategoryComponent cat = component();
            if (cat == null) {
                return;
            }
            for (Component c : new ArrayList<Component>(cat.modules)) {
                if (((ModuleComponent) c).mod == m) {
                    cat.removeModule(m, (ModuleComponent) c);
                    break;
                }
            }
        }
    }

    public static String freeName() {
        outer:
        for (int i = 1; i <= 30; ++i) {
            String s = "profile-" + i;
            for (Profile p : profiles.keySet()) {
                if (p.name.equals(s)) continue outer;
            }
            return s;
        }
        return "";
    }

    public static boolean create(String name) {
        if (name == null || !validName(name)) {
            return false;
        }
        JsonObject root = store();
        if (root.has(name)) {
            return false;
        }
        Profile p = new Profile(name, name);
        add(p, 0);
        if (p.save()) {
            return true;
        }
        remove(p, true, false);
        profiles.remove(p);
        return false;
    }

    public static boolean rename(Profile profile, String name) {
        if (profile == null || !validName(name)) {
            return false;
        }
        JsonObject root = store();
        if (root.has(name)) {
            return false;
        }
        if (root.has(profile.name)) {
            root.add(name, root.remove(profile.name));
        }
        profile.set(name, name);
        Module m = profiles.get(profile);
        if (m != null) {
            m.name = name;
        }
        RemoteState.save();
        return true;
    }

    public static void rename(String[] args) {
        if (!args[1].equalsIgnoreCase("rename")) {
            return;
        }
        if (current == null) {
            Console.print("&cNo profile selected.", 1);
            return;
        }
        String name = args[2];
        if (name.length() > MAX_NAME_LENGTH || !validName(name)) {
            Console.print("&cInvalid profile name.", 1);
            return;
        }
        for (Profile p : profiles.keySet()) {
            if (p.name.equals(name)) {
                Console.print("&cProfile already exists.", 1);
                return;
            }
        }
        if (!rename(current, name)) {
            Console.print("&cError renaming profile.", 1);
            return;
        }
        Console.print("&aRenamed profile:", 1);
        Console.print(name, 0);
    }
}
