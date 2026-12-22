package xyz.uwutils.module.player;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemShears;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.item.ItemTool;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.ResourceLocation;
import xyz.uwutils.backend.RemoteState;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.script.ScriptProtected;
import xyz.uwutils.util.PacketUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Maps items to fixed hotbar slots. Rules are ordered per slot; specific item
 * rules are matched before category rules, slots are resolved in 1..9 order.
 * Matching stacks in the inventory are swapped into place one click per delay.
 */
public class HotbarOrganizerModule extends Module {
    public static final int SLOTS = 9;
    private static final int RULES_PER_SLOT = 12;
    private static final String STATE_KEY = "hotbar_organizer";

    public static HotbarOrganizerModule instance;
    public static ButtonSetting editRules, autoMove, inventoryOnly;
    public static SliderSetting clickDelay;

    public final List<List<Rule>> slots = new ArrayList<List<Rule>>();
    private boolean loaded;
    private long lastClick;

    public HotbarOrganizerModule(int key) {
        super("Hotbar Organizer", Category.player, key);
        instance = this;
        for (int i = 0; i < SLOTS; i++) {
            this.slots.add(new ArrayList<Rule>());
        }
    }

    public void link() {
        editRules = (ButtonSetting) ModuleManager.setting(this, "Edit rules");
        autoMove = (ButtonSetting) ModuleManager.setting(this, "Auto move");
        inventoryOnly = (ButtonSetting) ModuleManager.setting(this, "Only in inventory");
        clickDelay = (SliderSetting) ModuleManager.setting(this, "Click delay");
    }

    @Override
    public void guiButtonToggled(ButtonSetting b) {
        if (b == editRules) {
            Minecraft.getMinecraft().displayGuiScreen(new xyz.uwutils.gui.HotbarOrganizerEditor());
        }
    }

    @Override
    public void onDisable() {
        this.lastClick = 0L;
    }

    public enum HotbarCategory {
        SWORDS("swords", "Swords", new ItemStack(Items.diamond_sword)) {
            @Override
            public boolean matches(Item item) {
                return item instanceof ItemSword;
            }
        },
        BLOCKS("blocks", "Blocks", new ItemStack(Item.getItemFromBlock(Blocks.stone))) {
            @Override
            public boolean matches(Item item) {
                return item instanceof ItemBlock;
            }
        },
        FOOD("food", "Food", new ItemStack(Items.golden_apple)) {
            @Override
            public boolean matches(Item item) {
                return item instanceof ItemFood;
            }
        },
        POTIONS("potions", "Potions", new ItemStack(Items.potionitem)) {
            @Override
            public boolean matches(Item item) {
                return item instanceof ItemPotion;
            }
        },
        PROJECTILES("projectiles", "Projectiles", new ItemStack(Items.arrow)) {
            @Override
            public boolean matches(Item item) {
                return item == Items.snowball || item == Items.egg || item == Items.arrow;
            }
        },
        PEARLS("pearls", "Ender pearls", new ItemStack(Items.ender_pearl)) {
            @Override
            public boolean matches(Item item) {
                return item == Items.ender_pearl;
            }
        },
        GAPPLES("gapples", "Golden apples", new ItemStack(Items.golden_apple)) {
            @Override
            public boolean matches(Item item) {
                return item == Items.golden_apple;
            }
        },
        TOOLS("tools", "Tools", new ItemStack(Items.diamond_pickaxe)) {
            @Override
            public boolean matches(Item item) {
                return item instanceof ItemTool || item instanceof ItemShears || item == Items.flint_and_steel;
            }
        },
        ARMOR("armor", "Armor", new ItemStack(Items.diamond_chestplate)) {
            @Override
            public boolean matches(Item item) {
                return item instanceof ItemArmor;
            }
        },
        BUCKETS("buckets", "Buckets", new ItemStack(Items.water_bucket)) {
            @Override
            public boolean matches(Item item) {
                return item == Items.bucket || item == Items.water_bucket || item == Items.lava_bucket;
            }
        },
        BOWS("bows", "Bows", new ItemStack(Items.bow)) {
            @Override
            public boolean matches(Item item) {
                return item == Items.bow;
            }
        },
        RODS("rods", "Fishing rods", new ItemStack(Items.fishing_rod)) {
            @Override
            public boolean matches(Item item) {
                return item == Items.fishing_rod;
            }
        };

        public final String key;
        public final String label;
        public final ItemStack icon;

        HotbarCategory(String key, String label, ItemStack icon) {
            this.key = key;
            this.label = label;
            this.icon = icon;
        }

        public abstract boolean matches(Item item);

        public static HotbarCategory byKey(String key) {
            if (key == null) {
                return null;
            }
            for (HotbarCategory category : values()) {
                if (category.key.equals(key)) {
                    return category;
                }
            }
            return null;
        }
    }

    public static final class Rule {
        public final boolean itemRule;
        public final String key;

        private Rule(boolean itemRule, String key) {
            this.itemRule = itemRule;
            this.key = key;
        }

        public static Rule item(Item item) {
            String name = registryName(item);
            return name == null ? null : new Rule(true, name);
        }

        public static Rule category(HotbarCategory category) {
            return category == null ? null : new Rule(false, category.key);
        }

        public boolean matches(ItemStack stack) {
            if (stack == null || stack.getItem() == null) {
                return false;
            }
            if (this.itemRule) {
                Item item = itemByKey(this.key);
                return item != null && stack.getItem() == item;
            }
            HotbarCategory category = HotbarCategory.byKey(this.key);
            return category != null && category.matches(stack.getItem());
        }

        public boolean sameAs(Rule other) {
            return other != null && this.itemRule == other.itemRule && this.key.equals(other.key);
        }

        public String label() {
            if (this.itemRule) {
                Item item = itemByKey(this.key);
                if (item != null) {
                    String name = displayName(item);
                    if (!name.isEmpty()) {
                        return name;
                    }
                }
                return this.key;
            }
            HotbarCategory category = HotbarCategory.byKey(this.key);
            return category == null ? this.key : category.label;
        }

        public ItemStack icon() {
            if (this.itemRule) {
                Item item = itemByKey(this.key);
                return item == null ? null : new ItemStack(item);
            }
            HotbarCategory category = HotbarCategory.byKey(this.key);
            return category == null ? null : category.icon;
        }
    }

    public static String registryName(Item item) {
        if (item == null) {
            return null;
        }
        try {
            ResourceLocation name = Item.itemRegistry.getNameForObject(item);
            return name == null ? null : name.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Item itemByKey(String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        try {
            return Item.itemRegistry.getObject(new ResourceLocation(key));
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String displayName(Item item) {
        if (item == null) {
            return "";
        }
        try {
            String name = new ItemStack(item).getDisplayName();
            if (name != null) {
                name = EnumChatFormatting.getTextWithoutFormattingCodes(name);
                if (name != null && !name.isEmpty()) {
                    return name;
                }
            }
        } catch (Throwable ignored) {
        }
        String registry = registryName(item);
        return registry == null ? "" : registry;
    }

    public List<Rule> rules(int slot) {
        this.ensureLoaded();
        return this.slots.get(Math.max(0, Math.min(SLOTS - 1, slot)));
    }

    public boolean hasRule(int slot, Rule rule) {
        if (rule == null) {
            return false;
        }
        List<Rule> list = this.rules(slot);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).sameAs(rule)) {
                return true;
            }
        }
        return false;
    }

    public boolean addRule(int slot, Rule rule) {
        this.ensureLoaded();
        if (rule == null || slot < 0 || slot >= SLOTS) {
            return false;
        }
        if (this.hasRule(slot, rule)) {
            return false;
        }
        List<Rule> list = this.slots.get(slot);
        if (list.size() >= RULES_PER_SLOT) {
            return false;
        }
        list.add(rule);
        this.saveState();
        return true;
    }

    public boolean removeRule(int slot, int index) {
        this.ensureLoaded();
        if (slot < 0 || slot >= SLOTS) {
            return false;
        }
        List<Rule> list = this.slots.get(slot);
        if (index < 0 || index >= list.size()) {
            return false;
        }
        list.remove(index);
        this.saveState();
        return true;
    }

    public void clearSlot(int slot) {
        this.ensureLoaded();
        if (slot < 0 || slot >= SLOTS) {
            return;
        }
        List<Rule> list = this.slots.get(slot);
        if (list.isEmpty()) {
            return;
        }
        list.clear();
        this.saveState();
    }

    public void clearAll() {
        this.ensureLoaded();
        boolean changed = false;
        for (int i = 0; i < SLOTS; i++) {
            if (!this.slots.get(i).isEmpty()) {
                this.slots.get(i).clear();
                changed = true;
            }
        }
        if (changed) {
            this.saveState();
        }
    }

    private void ensureLoaded() {
        if (this.loaded) {
            return;
        }
        this.loaded = true;
        try {
            JsonObject root = RemoteState.getObject(STATE_KEY);
            if (root == null) {
                return;
            }
            JsonElement slotsElement = root.get("slots");
            if (slotsElement == null || !slotsElement.isJsonArray()) {
                return;
            }
            JsonArray slotArray = slotsElement.getAsJsonArray();
            for (int s = 0; s < SLOTS && s < slotArray.size(); s++) {
                JsonElement slotElement = slotArray.get(s);
                if (slotElement == null || !slotElement.isJsonArray()) {
                    continue;
                }
                for (JsonElement ruleElement : slotElement.getAsJsonArray()) {
                    if (ruleElement == null || !ruleElement.isJsonObject()) {
                        continue;
                    }
                    JsonObject ruleObject = ruleElement.getAsJsonObject();
                    JsonElement type = ruleObject.get("type");
                    JsonElement key = ruleObject.get("key");
                    if (type == null || key == null || !type.isJsonPrimitive() || !key.isJsonPrimitive()) {
                        continue;
                    }
                    String typeName = type.getAsString();
                    String ruleKey = key.getAsString();
                    if (ruleKey.isEmpty()) {
                        continue;
                    }
                    Rule rule = null;
                    if ("item".equals(typeName)) {
                        if (itemByKey(ruleKey) != null) {
                            rule = new Rule(true, ruleKey);
                        }
                    } else if ("category".equals(typeName)) {
                        if (HotbarCategory.byKey(ruleKey) != null) {
                            rule = new Rule(false, ruleKey);
                        }
                    }
                    if (rule != null) {
                        this.addLoaded(this.slots.get(s), rule);
                    }
                }
            }
        } catch (Throwable ignored) {
            // Corrupt state must never break the tick loop; start with empty rules.
        }
    }

    private void addLoaded(List<Rule> list, Rule rule) {
        if (list.size() >= RULES_PER_SLOT) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).sameAs(rule)) {
                return;
            }
        }
        list.add(rule);
    }

    private void saveState() {
        try {
            JsonObject root = new JsonObject();
            root.addProperty("version", 1);
            JsonArray slotArray = new JsonArray();
            for (int s = 0; s < SLOTS; s++) {
                JsonArray ruleArray = new JsonArray();
                List<Rule> list = this.slots.get(s);
                for (int i = 0; i < list.size(); i++) {
                    Rule rule = list.get(i);
                    JsonObject ruleObject = new JsonObject();
                    ruleObject.addProperty("type", rule.itemRule ? "item" : "category");
                    ruleObject.addProperty("key", rule.key);
                    ruleArray.add(ruleObject);
                }
                slotArray.add(ruleArray);
            }
            root.add("slots", slotArray);
            RemoteState.set(STATE_KEY, root);
        } catch (Throwable ignored) {
        }
    }

    private int desiredSlot(ItemStack stack) {
        for (int pass = 0; pass < 2; pass++) {
            boolean itemPass = pass == 0;
            for (int s = 0; s < SLOTS; s++) {
                List<Rule> list = this.slots.get(s);
                for (int i = 0; i < list.size(); i++) {
                    Rule rule = list.get(i);
                    if (rule.itemRule == itemPass && rule.matches(stack)) {
                        return s;
                    }
                }
            }
        }
        return -1;
    }

    @Override
    public void onUpdate() {
        if (!autoMove.isToggled()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.theWorld == null || mc.playerController == null) {
            return;
        }
        if (mc.thePlayer.getHealth() <= 0.0f) {
            return;
        }
        if (mc.currentScreen != null && !(mc.currentScreen instanceof GuiInventory)) {
            return;
        }
        if (inventoryOnly.isToggled() && mc.currentScreen == null) {
            return;
        }
        if (PacketUtils.sentClickWindow) {
            return;
        }
        this.ensureLoaded();
        long now = System.currentTimeMillis();
        long delay = (long) Math.max(0.0, clickDelay.getInput());
        if (now - this.lastClick < delay) {
            return;
        }
        if (this.tryMove(mc)) {
            this.lastClick = now;
        }
    }

    private boolean tryMove(Minecraft mc) {
        Container container = mc.thePlayer.inventoryContainer;
        if (container == null || mc.thePlayer.openContainer != container) {
            return false;
        }
        // ContainerPlayer slot order: 9..35 main inventory, 36..44 hotbar 1..9.
        for (int cs = 9; cs <= 44; cs++) {
            ItemStack stack = container.getSlot(cs).getStack();
            if (stack == null || stack.getItem() == null) {
                continue;
            }
            int desired = this.desiredSlot(stack);
            if (desired < 0) {
                continue;
            }
            if (cs >= 36 && cs - 36 == desired) {
                continue;
            }
            int targetSlot = 36 + desired;
            ItemStack occupant = container.getSlot(targetSlot).getStack();
            if (occupant != null) {
                int occupantDesired = this.desiredSlot(occupant);
                if (occupantDesired == desired) {
                    // Target is already serving its rule; only swap for a strictly larger identical stack.
                    boolean sameItem = occupant.getItem() == stack.getItem()
                            && occupant.getMetadata() == stack.getMetadata()
                            && ItemStack.areItemStackTagsEqual(occupant, stack);
                    if (!sameItem || stack.stackSize <= occupant.stackSize) {
                        continue;
                    }
                }
            }
            ScriptProtected.guiClick(cs, desired, 2);
            return true;
        }
        return false;
    }
}
