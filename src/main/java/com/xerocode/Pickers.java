package com.xerocode;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

public final class Pickers {
    private static final Map<String, ItemStack> POTION_ITEMS = new HashMap<>();

    public static ItemStack potionStack(String effectId) {
        ItemStack cached = POTION_ITEMS.get(effectId);
        if (cached != null) return cached;
        ItemStack stack = new ItemStack(Items.POTION);
        try {
            Identifier id = Identifier.tryParse(effectId);
            Holder.Reference<MobEffect> entry = id == null ? null
                    : BuiltInRegistries.MOB_EFFECT.get(id).orElse(null);
            if (entry != null)
                stack.set(DataComponents.POTION_CONTENTS, new PotionContents(
                        Optional.empty(), Optional.empty(),
                        List.of(new MobEffectInstance(entry, 1)), Optional.empty()));
        } catch (RuntimeException ignored) {
        }
        POTION_ITEMS.put(effectId, stack);
        return stack;
    }

    public static final class Entry {
        public final String id, name, category, item, description, skin;
        public final List<String> extras;
        Entry(String id, String name, String category, String item, String description,
              List<String> extras, String skin) {
            this.id = id;
            this.name = name;
            this.category = category;
            this.item = item;
            this.description = description;
            this.extras = extras;
            this.skin = skin;
        }
        public boolean has(String extra) { return extras.contains(extra); }
        public ItemStack picture() { return Catalog.stackOf(item, false, skin); }
    }

    public static final List<Entry> SOUNDS = new ArrayList<>();
    public static final List<Entry> PARTICLES = new ArrayList<>();
    public static final List<Entry> POTIONS = new ArrayList<>();

    public static final Map<String, Integer> SOUND_CATEGORIES = new LinkedHashMap<>();
    public static final Map<String, Integer> PARTICLE_CATEGORIES = new LinkedHashMap<>();
    public static final Map<String, Integer> POTION_CATEGORIES = new LinkedHashMap<>();

    private static final Map<String, Entry> BY_ID = new HashMap<>();
    private static final String SOUND_ITEM = "minecraft:nautilus_shell";
    private static final String HEAD_ITEM = "minecraft:player_head";

    public static final String MOTION = "Движение", COLOR = "Цвет", SIZE = "Размер",
            MATERIAL = "Материал", TO_COLOR = "Цвет перехода";

    public static final List<String> SOURCES = List.of(
            "MASTER", "MUSIC", "RECORDS", "WEATHER", "BLOCKS", "HOSTILE", "NEUTRAL", "PLAYERS",
            "AMBIENT", "VOICE");

    public static String sourceName(String id) {
        return switch (id) {
            case "MASTER" -> "Общий";
            case "MUSIC" -> "Музыка";
            case "RECORDS" -> "Пластинки";
            case "WEATHER" -> "Погода";
            case "BLOCKS" -> "Блоки";
            case "HOSTILE" -> "Враждебные";
            case "NEUTRAL" -> "Мирные";
            case "PLAYERS" -> "Игроки";
            case "AMBIENT" -> "Окружение";
            case "VOICE" -> "Голос";
            default -> id;
        };
    }

    public static boolean loaded() { return !PARTICLES.isEmpty(); }

    public static void load() {
        if (loaded()) return;
        try {
            JsonObject root = Json.asset(Pickers.class, "pickers.json");
            if (root == null) return;

            if (root.has("sounds")) {
                JsonArray heads = root.has("heads") ? root.getAsJsonArray("heads") : new JsonArray();
                for (JsonElement ce : root.getAsJsonArray("sounds")) {
                    JsonObject co = ce.getAsJsonObject();
                    String cat = co.get("n").getAsString();
                    JsonArray list = co.getAsJsonArray("v");
                    JsonArray faces = co.has("h") ? co.getAsJsonArray("h") : new JsonArray();
                    SOUND_CATEGORIES.put(cat, list.size());
                    for (int i = 0; i < list.size(); i++) {
                        String id = list.get(i).getAsString();
                        String skin = skin(heads, faces, i);
                        add(SOUNDS, new Entry("minecraft:" + id, id, cat,
                                skin.isEmpty() ? SOUND_ITEM : HEAD_ITEM, "", List.of(), skin));
                    }
                }
            }
            readList(root, "particles", PARTICLES, PARTICLE_CATEGORIES);
            readList(root, "potions", POTIONS, POTION_CATEGORIES);
        } catch (Exception e) {
            XeroCode.LOG.error("[xerocode] failed to read pickers.json", e);
        }
    }

    private static String skin(JsonArray heads, JsonArray faces, int i) {
        return i < faces.size() ? heads.get(faces.get(i).getAsInt()).getAsString() : "";
    }

    private static void readList(JsonObject root, String key, List<Entry> out,
                                 Map<String, Integer> categories) {
        if (!root.has(key)) return;
        for (JsonElement e : root.getAsJsonArray(key)) {
            JsonObject o = e.getAsJsonObject();
            List<String> extras = new ArrayList<>();
            if (o.has("x")) for (JsonElement xe : o.getAsJsonArray("x")) extras.add(xe.getAsString());
            String cat = str(o, "c");
            Entry entry = new Entry(o.get("id").getAsString(), str(o, "n"), cat, str(o, "i"),
                    str(o, "d"), extras, "");
            add(out, entry);
            categories.merge(cat, 1, Integer::sum);
        }
    }

    private static final char SOUND = 's', PARTICLE = 'p', POTION = 'e';

    private static void add(List<Entry> list, Entry e) {
        list.add(e);
        BY_ID.put(key(list == SOUNDS ? SOUND : list == PARTICLES ? PARTICLE : POTION, e.id), e);
    }

    private static String key(char tag, String id) { return tag + "\0" + id; }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    public static Entry sound(String id)    { return BY_ID.get(key(SOUND, id)); }
    public static Entry particle(String id) { return BY_ID.get(key(PARTICLE, id)); }
    public static Entry potion(String id)   { return BY_ID.get(key(POTION, id)); }

    public static String soundName(String id) {
        Entry e = sound(id);
        return e != null ? e.name : (id == null ? "" : id.replace("minecraft:", ""));
    }

    public static String particleName(String id) {
        Entry e = particle(id);
        return e != null ? e.name : (id == null ? "" : id);
    }

    public static String potionName(String id) {
        Entry e = potion(id);
        return e != null ? e.name : (id == null ? "" : id.replace("minecraft:", ""));
    }

    private Pickers() {}
}
