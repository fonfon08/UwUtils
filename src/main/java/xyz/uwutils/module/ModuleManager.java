package xyz.uwutils.module;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.DescriptionSetting;
import xyz.uwutils.module.setting.Setting;
import xyz.uwutils.module.setting.SliderSetting;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ModuleManager {
    public static final List<Module> modules = new ArrayList<Module>();
    public static GuiModule gui;
    public static CommandLineModule commandLine;
    public static ChatCommandsModule chatCommands;
    public static IrcModule irc;
    public static SettingsModule settings;
    public static AssistantModule assistant;
    public static HudModule hud;
    public static final List<Module> enabledModules = new ArrayList<Module>();
    public static final List<Module> afterDisableQueue = new ArrayList<Module>();
    public static final List<Module> closet = new ArrayList<Module>();
    public static final List<Module> hudOrder = new ArrayList<Module>();
    private static final java.util.Set<String> CLOSET = new java.util.HashSet<String>(java.util.Arrays.asList(
            "AutoClicker", "AimAssist", "Backtrack", "ClickAssist", "Hitbox", "Hit Select", "Jump Reset", "Reach", "Reduce",
            "Velocity", "WTap", "Sprint", "AutoBlockin", "AutoTool", "Delay Remover", "FastMine", "FastPlace", "GhostHand",
            "NoRotate", "AntiBot", "Weather", "BreakProgress", "AutoRequeue", "AutoWho", "Bed Wars", "Sky Wars", "AntiCheat",
            "Chat Bypass", "Hit Particles", "Latency Alerts", "Chat Commands", "IRC", "Clutch"));
    private static final List<Module> linked = new ArrayList<Module>();

    private ModuleManager() {
    }

    public static void init() {
        JsonArray arr = new JsonParser().parse(new InputStreamReader(
                ModuleManager.class.getResourceAsStream("/assets/uwutils/modules.json"), StandardCharsets.UTF_8)).getAsJsonArray();
        for (JsonElement e : arr) {
            JsonObject o = e.getAsJsonObject();
            Module m;
            if (!o.get("failed").isJsonNull()) {
                m = new xyz.uwutils.module.render.ShadersModule(0);
            } else {
                String name = o.get("name").getAsString();
                Category cat = Category.valueOf(o.get("category").getAsString());
                int key = o.get("key").getAsInt();
                if (name.equals("Gui")) {
                    m = gui = new GuiModule(key);
                } else if (name.equals("Command Line")) {
                    m = commandLine = new CommandLineModule(key);
                } else if (name.equals("Chat Commands")) {
                    m = chatCommands = new ChatCommandsModule(key);
                } else if (name.equals("IRC")) {
                    m = irc = new IrcModule(key);
                } else if (name.equals("Settings")) {
                    m = settings = new SettingsModule(key);
                } else if (name.equals("Assistant")) {
                    m = assistant = new AssistantModule(key);
                } else if (name.equals(xyz.uwutils.script.ScriptManager.MANAGER_NAME) && cat == Category.scripts) {
                    m = new ScriptManagerModule(cat, key);
                    linked.add(m);
                } else if (name.equals(xyz.uwutils.client.Profiles.MANAGER_NAME) && cat == Category.profiles) {
                    m = new ProfileManagerModule(cat, key);
                    linked.add(m);
                } else if (name.equals("Fake Chat")) {
                    m = new FakeChatModule(cat, key);
                } else if ((m = render(name, key)) != null) {
                    linked.add(m);
                } else {
                    m = new Module(name, cat, key);
                }
                m.noToggle = o.get("noToggle").getAsBoolean();
                m.hidden = o.get("hidden").getAsBoolean();
                m.lite = o.get("lite").getAsBoolean();
                for (JsonElement se : o.getAsJsonArray("settings")) {
                    m.registerSetting(setting(se.getAsJsonObject()));
                }
                if (name.equals("HUD")) {
                    hud = (HudModule) m;
                }
            }
            add(m);
            if (CLOSET.contains(m.getName())) {
                closet.add(m);
            }
        }
        gui.link();
        commandLine.link();
        chatCommands.link();
        if (irc != null) {
            irc.link();
        }
        settings.link();
        if (assistant != null) {
            assistant.link();
        }
        for (Module m : linked) {
            m.link();
        }
        if (chatCommands != null) {
            chatCommands.enable();
        }
        if (get("Sprint") != null) {
            get("Sprint").enable();
        }
        if (hud != null) {
            hud.enable();
        }
    }

    private static Module render(String name, int key) {
        switch (name) {
            case "HUD": return new HudModule(key);
            case "Test": return new xyz.uwutils.module.dev.TestModule(key);
            case "View Packets": return new xyz.uwutils.module.dev.ViewPacketsModule(key);
            case "Debug AC": return new xyz.uwutils.module.dev.DebugAcModule(key);
            case "AntiDebuff": return new xyz.uwutils.module.render.AntiDebuffModule(key);
            case "AntiShuffle": return new xyz.uwutils.module.render.AntiShuffleModule(key);
            case "BedESP": return new xyz.uwutils.module.render.BedESPModule(key);
            case "BreakProgress": return new xyz.uwutils.module.render.BreakProgressModule(key);
            case "Chams": return new xyz.uwutils.module.render.ChamsModule(key);
            case "ChestESP": return new xyz.uwutils.module.render.ChestESPModule(key);
            case "Damage Tags": return new xyz.uwutils.module.render.DamageTagsModule(key);
            case "Extend Camera": return new xyz.uwutils.module.render.ExtendCameraModule(key);
            case "Extra Bobbing": return new xyz.uwutils.module.render.ExtraBobbingModule(key);
            case "Fall View": return new xyz.uwutils.module.render.FallViewModule(key);
            case "Indicators": return new xyz.uwutils.module.render.IndicatorsModule(key);
            case "ItemESP": return new xyz.uwutils.module.render.ItemESPModule(key);
            case "MobESP": return new xyz.uwutils.module.render.MobESPModule(key);
            case "Nametags": return new xyz.uwutils.module.render.NametagsModule(key);
            case "NoCameraClip": return new xyz.uwutils.module.render.NoCameraClipModule(key);
            case "NoHurtCam": return new xyz.uwutils.module.render.NoHurtCamModule(key);
            case "PlayerESP": return new xyz.uwutils.module.render.PlayerESPModule(key);
            case "Radar": return new xyz.uwutils.module.render.RadarModule(key);
            case "TargetHUD": return new xyz.uwutils.module.render.TargetHudModule(key);
            case "Stats Overlay": return new xyz.uwutils.module.render.StatsOverlayModule(key);
            case "Scoreboard": return new xyz.uwutils.module.render.ScoreboardModule(key);
            case "Tracers": return new xyz.uwutils.module.render.TracersModule(key);
            case "Trajectories": return new xyz.uwutils.module.render.TrajectoriesModule(key);
    case "Spotify": return new xyz.uwutils.module.render.SpotifyModule(key);
    case "Trails": return new xyz.uwutils.module.render.TrailsModule(key);
    case "Armor Status": return new xyz.uwutils.module.render.ArmorStatusModule(key);
            case "Xray": return new xyz.uwutils.module.render.XrayModule(key);
            case "Weather": return new xyz.uwutils.module.world.WeatherModule(key);
            case "Sprint": return new xyz.uwutils.module.movement.SprintModule(key);
            case "AutoRequeue": return new xyz.uwutils.module.minigames.AutoRequeueModule(key);
            case "Stop Motion": return new xyz.uwutils.module.movement.StopMotionModule(key);
            case "Limbo": return new xyz.uwutils.module.network.LimboModule(key);
            case "Delay Remover": return new xyz.uwutils.module.player.DelayRemoverModule(key);
            case "GhostHand": return new xyz.uwutils.module.player.GhostHandModule(key);
            case "KeepSprint": return new xyz.uwutils.module.movement.KeepSprintModule(key);
            case "NoRotate": return new xyz.uwutils.module.player.NoRotateModule(key);
            case "AutoWho": return new xyz.uwutils.module.minigames.AutoWhoModule(key);
            case "Latency Alerts": return new xyz.uwutils.module.other.LatencyAlertsModule(key);
            case "VPN Status": return new xyz.uwutils.module.network.VpnStatusModule(key);
            case "Timer": return new xyz.uwutils.module.movement.TimerModule(key);
            case "AutoJump": return new xyz.uwutils.module.player.AutoJumpModule(key);
            case "AutoTool": return new xyz.uwutils.module.player.AutoToolModule(key);
            case "AutoSwap": return new xyz.uwutils.module.player.AutoSwapModule(key);
            case "FastPlace": return new xyz.uwutils.module.player.FastPlaceModule(key);
            case "Scaffold": return new xyz.uwutils.module.player.ScaffoldModule(key);
            case "Tower": return new xyz.uwutils.module.player.TowerModule(key);
            case "Reach": return new xyz.uwutils.module.combat.ReachModule(key);
            case "Hitbox": return new xyz.uwutils.module.combat.HitboxModule(key);
            case "SafeWalk": return new xyz.uwutils.module.player.SafeWalkModule(key);
            case "Teleport": return new xyz.uwutils.module.movement.TeleportModule(key);
            case "45 Jump": return new xyz.uwutils.module.movement.Jump45Module(key);
            case "Dolphin": return new xyz.uwutils.module.movement.DolphinModule(key);
            case "Hit Particles": return new xyz.uwutils.module.other.HitParticlesModule(key);
            case "Duels Stats": return new xyz.uwutils.module.minigames.DuelsStatsModule(key);
            case "Bridge Info": return new xyz.uwutils.module.minigames.BridgeInfoModule(key);
            case "Sumo Fences": return new xyz.uwutils.module.minigames.SumoFencesModule(key);
            case "AntiBot": return new xyz.uwutils.module.world.AntiBotModule(key);
            case "Reduce": return new xyz.uwutils.module.combat.ReduceModule(key);
            case "Boost": return new xyz.uwutils.module.movement.BoostModule(key);
            case "TPAura": return new xyz.uwutils.module.combat.TPAuraModule(key);
            case "Velocity": return new xyz.uwutils.module.combat.VelocityModule(key);
            case "Stasis": return new xyz.uwutils.module.movement.StasisModule(key);
            case "Fly": return new xyz.uwutils.module.movement.FlyModule(key);
            case "WTap": return new xyz.uwutils.module.combat.WTapModule(key);
            case "Speed": return new xyz.uwutils.module.movement.SpeedModule(key);
            case "FastMine": return new xyz.uwutils.module.player.FastMineModule(key);
            case "AntiFireball": return new xyz.uwutils.module.player.AntiFireballModule(key);
            case "Jump Reset": return new xyz.uwutils.module.combat.JumpResetModule(key);
            case "Water Bucket": return new xyz.uwutils.module.player.WaterBucketModule(key);
            case "Clutch": return new xyz.uwutils.module.player.ClutchModule(key);
            case "AutoClicker": return new xyz.uwutils.module.combat.AutoClickerModule(key);
            case "ClickAssist": return new xyz.uwutils.module.combat.ClickAssistModule(key);
            case "NoFall": return new xyz.uwutils.module.player.NoFallModule(key);
            case "AutoLadder": return new xyz.uwutils.module.player.AutoLadderModule(key);
            case "AimAssist": return new xyz.uwutils.module.combat.AimAssistModule(key);
            case "Hit Select": return new xyz.uwutils.module.combat.HitSelectModule(key);
            case "Fake Lag": return new xyz.uwutils.module.network.FakeLagModule(key);
            case "AntiAFK": return new xyz.uwutils.module.player.AntiAFKModule(key);
            case "Blink": return new xyz.uwutils.module.network.BlinkModule(key);
            case "VClip": return new xyz.uwutils.module.movement.VClipModule(key);
            case "AutoBlock": return new xyz.uwutils.module.combat.AutoBlockModule(key);
            case "AntiKnockback": return new xyz.uwutils.module.combat.AntiKnockbackModule(key);
            case "Displace": return new xyz.uwutils.module.combat.DisplaceModule(key);
            case "KillAura": return new xyz.uwutils.module.combat.KillAuraModule(key);
            case "Bhop": return new xyz.uwutils.module.movement.BhopModule(key);
            case "InvMove": return new xyz.uwutils.module.movement.InvMoveModule(key);
            case "Long Jump": return new xyz.uwutils.module.movement.LongJumpModule(key);
            case "NoSlow": return new xyz.uwutils.module.movement.NoSlowModule(key);
            case "TargetStrafe": return new xyz.uwutils.module.movement.TargetStrafeModule(key);
            case "AutoBlockin": return new xyz.uwutils.module.player.AutoBlockinModule(key);
            case "AutoPlace": return new xyz.uwutils.module.player.AutoPlaceModule(key);
            case "BedAura": return new xyz.uwutils.module.player.BedAuraModule(key);
            case "Freecam": return new xyz.uwutils.module.player.FreecamModule(key);
            case "InvManager": return new xyz.uwutils.module.player.InvManagerModule(key);
            case "Hotbar Organizer": return new xyz.uwutils.module.player.HotbarOrganizerModule(key);
            case "Backtrack": return new xyz.uwutils.module.network.BacktrackModule(key);
            case "Freeze": return new xyz.uwutils.module.network.FreezeModule(key);
            case "Lag Range": return new xyz.uwutils.module.network.LagRangeModule(key);
            case "Bed Wars": return new xyz.uwutils.module.minigames.BedWarsModule(key);
            case "Murder Mystery": return new xyz.uwutils.module.minigames.MurderMysteryModule(key);
            case "Sky Wars": return new xyz.uwutils.module.minigames.SkyWarsModule(key);
            case "Speed Builders": return new xyz.uwutils.module.minigames.SpeedBuildersModule(key);
            case "AntiCheat": return new xyz.uwutils.module.other.AntiCheatModule(key);
            default: return null;
        }
    }

    private static Setting setting(JsonObject s) {
        String t = s.get("t").getAsString();
        String name = s.get("name").getAsString();
        if (t.equals("toggle")) {
            return new ButtonSetting(name, s.get("value").getAsBoolean());
        }
        if (t.equals("button")) {
            return new ButtonSetting(name);
        }
        if (t.equals("desc")) {
            return new DescriptionSetting(name);
        }
        String[] options = null;
        if (!s.get("options").isJsonNull()) {
            JsonArray a = s.getAsJsonArray("options");
            options = new String[a.size()];
            for (int i = 0; i < options.length; i++) options[i] = a.get(i).getAsString();
        }
        HashMap<Double, String> labels = null;
        if (!s.get("labels").isJsonNull()) {
            labels = new HashMap<Double, String>();
            for (Map.Entry<String, JsonElement> l : s.getAsJsonObject("labels").entrySet()) {
                labels.put(Double.parseDouble(l.getKey()), l.getValue().getAsString());
            }
        }
        return new SliderSetting(name, s.get("prefix").getAsString(), s.get("suffix").getAsString(), s.get("value").getAsDouble(),
                s.get("min").getAsDouble(), s.get("max").getAsDouble(), s.get("step").getAsDouble(), options, labels);
    }

    private static final Map<String, Module> byName = new HashMap<String, Module>();
    private static final Map<String, Module> byLowerName = new HashMap<String, Module>();
    public static final Map<String, List<String>> categories = new HashMap<String, List<String>>();

    public static void add(Module m) {
        modules.add(m);
        hudOrder.add(m);
        byName.put(m.getName(), m);
        byLowerName.put(m.getName().toLowerCase(), m);
        categories.computeIfAbsent(m.moduleCategory().name(), k -> new ArrayList<String>()).add(m.getName());
    }

    public static void remove(Module m) {
        modules.remove(m);
        hudOrder.remove(m);
        byName.remove(m.getName());
        byLowerName.remove(m.getName().toLowerCase());
        List<String> list = categories.get(m.moduleCategory().name());
        if (list != null) {
            list.remove(m.getName());
        }
    }

    public static Module get(String name) {
        return byName.get(name);
    }

    public static Module script(String name) {
        Module m = byName.get(name);
        return m == null || m.isProfile() ? null : m;
    }

    public static Module getIgnoreCase(String name) {
        return byLowerName.get(name.toLowerCase());
    }

    public static Module enabled(String name) {
        Module m = get(name);
        return m != null && m.isEnabled() ? m : null;
    }

    public static Setting setting(Module m, String name) {
        for (Setting s : m.getSettings()) {
            if (s.getName().equals(name)) return s;
        }
        throw new IllegalStateException(m.getName() + " has no setting " + name);
    }
}
