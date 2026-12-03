package com.xerocode;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.client.Minecraft;

public final class Script {
    public static final class Node {
        public final Catalog.Action action;
        public final Map<Integer, List<Value>> values = new LinkedHashMap<>();
        public final Map<Integer, String> markers = new LinkedHashMap<>();
        public final Map<Integer, Value> markerVars = new LinkedHashMap<>();
        public final List<Node> body = new ArrayList<>();

        public List<Catalog.Arg> dynArgs;
        public List<Catalog.Setting> dynSettings;
        public List<String> dynKeys = new ArrayList<>(), dynMarkerKeys = new ArrayList<>();
        public transient Value dynIcon;
        public transient Value dynDisplay;

        public JsonObject raw;
        public Node cond;
        public boolean folded;

        public Node(Catalog.Action action) {
            this.action = action;
            for (int i = 0; i < action.settings.size(); i++)
                markers.put(i, action.settings.get(i).def);
        }

        public List<Catalog.Arg> args() { return dynArgs == null ? action.args : dynArgs; }

        public int shownArg(int place) { return dynArgs == null ? action.shownArg(place) : place; }

        public List<Catalog.Setting> settings() {
            List<Catalog.Setting> base = dynSettings == null ? action.settings : dynSettings;
            List<Catalog.Setting> extra = Catalog.extraSettings(action);
            if (extra.isEmpty()) return base;
            if (settingsCache == null || settingsBase != base) {
                List<Catalog.Setting> merged = new ArrayList<>(base.size() + extra.size());
                merged.addAll(base);
                merged.addAll(extra);
                settingsBase = base;
                settingsCache = merged;
            }
            return settingsCache;
        }

        private List<Catalog.Setting> settingsCache, settingsBase;

        public int settingIndex(String label) {
            List<Catalog.Setting> list = settings();
            for (int i = 0; i < list.size(); i++) if (list.get(i).label.equals(label)) return i;
            return -1;
        }

        public String settingOf(String label) {
            int i = settingIndex(label);
            return i < 0 ? null : marker(i);
        }

        public void setSetting(String label, String option) {
            int i = settingIndex(label);
            if (i >= 0) markers.put(i, option);
        }

        public boolean inverted() {
            return Catalog.INVERT_ON.equals(settingOf(Catalog.INVERT));
        }

        public boolean isCall() { return action == Catalog.CALL; }
        public boolean isFunction() { return action == Catalog.FUNCTION; }
        public boolean isProcess() { return action == Catalog.PROCESS; }
        public boolean isStart() { return action == Catalog.START_PROCESS; }
        public boolean declares() { return isFunction() || isProcess(); }
        public boolean invokes() { return isCall() || isStart(); }

        public boolean wraps() { return action.category != null && action.category.wraps(); }
        public boolean isHat() { return action.category != null && action.category.isEvent(); }

        public List<Value> valuesOf(int argIndex) {
            return values.computeIfAbsent(argIndex, k -> new ArrayList<>());
        }
        public Value value(int argIndex) {
            List<Value> v = values.get(argIndex);
            return v == null || v.isEmpty() ? null : v.get(0);
        }
        public String marker(int settingIndex) {
            Catalog.Setting s = settings().get(settingIndex);
            return markers.getOrDefault(settingIndex, s.def);
        }
        public Value markerVar(int settingIndex) { return markerVars.get(settingIndex); }

        public void bindMarker(int settingIndex, Value variable) {
            if (variable == null || variable.name.isBlank()) markerVars.remove(settingIndex);
            else markerVars.put(settingIndex, variable.copy());
        }

        public void cycleMarker(int settingIndex, boolean forward) {
            Catalog.Setting s = settings().get(settingIndex);
            if (s.options.isEmpty()) return;
            int i = Math.max(0, s.options.indexOf(marker(settingIndex)));
            i = (i + (forward ? 1 : s.options.size() - 1)) % s.options.size();
            markers.put(settingIndex, s.options.get(i));
        }

        public Node copy() {
            Node n = new Node(action);
            values.forEach((k, v) -> {
                List<Value> c = new ArrayList<>(v.size());
                for (Value x : v) c.add(x.copy());
                n.values.put(k, c);
            });
            n.markers.clear();
            n.markers.putAll(markers);
            markerVars.forEach((k, v) -> n.markerVars.put(k, v.copy()));
            if (dynArgs != null) n.dynArgs = new ArrayList<>(dynArgs);
            if (dynSettings != null) n.dynSettings = new ArrayList<>(dynSettings);
            n.dynKeys = new ArrayList<>(dynKeys);
            n.dynMarkerKeys = new ArrayList<>(dynMarkerKeys);
            if (raw != null) n.raw = raw.deepCopy();
            if (cond != null) n.cond = cond.copy();
            for (Node c : body) n.body.add(c.copy());
            return n;
        }
    }

    public static final class Root {
        public double x, y;
        public final String id;
        public final List<Node> chain = new ArrayList<>();
        public boolean folded;

        public int view;
        private String frozen, bytesOf;
        private byte[] bytes;
        private boolean coded;
        private int codedView, codeBase, codeStep;
        private int frozenHash;
        private double frozenX, frozenY;

        public boolean foldable() { return chain.size() > 1; }

        public boolean hides() { return folded && foldable(); }

        public Root(double x, double y) { this(x, y, newId()); }

        public Root(double x, double y, String id) {
            this.x = x;
            this.y = y;
            this.id = id == null || id.isBlank() ? newId() : id;
        }
    }

    private static final java.security.SecureRandom IDS = new java.security.SecureRandom();

    public static String newId() {
        byte[] raw = new byte[6];
        IDS.nextBytes(raw);
        StringBuilder sb = new StringBuilder(12);
        for (byte b : raw) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    public Root rootById(String id) {
        for (Root r : roots) if (r.id.equals(id)) return r;
        return null;
    }

    public Root rootOf(Node node) {
        for (Root r : roots) if (holds(r.chain, node)) return r;
        return null;
    }

    private static boolean holds(List<Node> chain, Node node) {
        for (Node n : chain) {
            if (n == node) return true;
            if (n.cond != null && holds(List.of(n.cond), node)) return true;
            if (holds(n.body, node)) return true;
        }
        return false;
    }

    public static int rootHash(Root r) {
        int h = Double.hashCode(r.x) * 31 + Double.hashCode(r.y);
        return chainHash(h, r.chain);
    }

    public static int blocks(List<Node> chain) {
        int n = 0;
        for (Node k : chain) n += 1 + blocks(k.body);
        return n;
    }

    public static int blocksIn(List<Root> roots) {
        int n = 0;
        for (Root r : roots) n += blocks(r.chain);
        return n;
    }

    public final List<Root> roots = new ArrayList<>();
    public int paletteW;
    public double viewX = 60, viewY = 50, viewZoom = 1;

    public transient boolean fitOnOpen;
    public transient boolean scratch;
    public transient String scratchLabel = "";

    public static Script scratch(String label) {
        Script s = new Script();
        s.scratch = true;
        s.scratchLabel = label;
        return s;
    }

    public transient String plot = "";
    public transient Path home;
    private transient String savedShell;
    private transient String[] savedParts;
    private transient Path savedPath;

    static Path dir() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("xerocode");
    }

    public static Path file() { return dir().resolve("script.json"); }

    public static Path file(String plot) {
        return plot == null || plot.isEmpty() ? file()
                : dir().resolve("worlds").resolve(plot + ".json");
    }

    private static Path adopted() { return dir().resolve("worlds/adopted.txt"); }

    private static void adopt(String plot) {
        try {
            if (plot.isEmpty() || Files.exists(adopted()) || !Files.exists(file())) return;
            Path into = file(plot);
            if (Files.exists(into)) return;
            Script was = read(file());
            if (was.roots.isEmpty()) return;
            Files.createDirectories(into.getParent());
            Files.copy(file(), into);
            Files.writeString(adopted(), plot, StandardCharsets.UTF_8);
        } catch (Exception e) {
            XeroCode.LOG.warn("[xerocode] не вышло привязать прежний скрипт к миру", e);
        }
    }

    public JsonObject toJson() { return toJson(roots); }

    private static JsonObject rootJson(Root r) {
        JsonObject ro = new JsonObject();
        ro.addProperty("id", r.id);
        ro.addProperty("x", r.x);
        ro.addProperty("y", r.y);
        if (r.hides()) ro.addProperty("f", true);
        ro.add("chain", writeChain(r.chain));
        return ro;
    }

    public static String frozen(Root r) {
        int h = viewHash(r);
        if (r.frozen == null || h != r.frozenHash || r.x != r.frozenX || r.y != r.frozenY) {
            r.frozen = rootJson(r).toString();
            r.frozenHash = h;
            r.frozenX = r.x;
            r.frozenY = r.y;
        }
        return r.frozen;
    }

    public static Root thaw(String text) {
        return readRoot(JsonParser.parseString(text).getAsJsonObject());
    }

    private static byte[] frozenBytes(Root r, String text) {
        if (r.bytesOf != text) {
            r.bytes = text.getBytes(StandardCharsets.UTF_8);
            r.bytesOf = text;
        }
        return r.bytes;
    }

    private static byte[] joined(String shell, List<Root> list, String[] parts) {
        byte[] head = shell.substring(0, shell.length() - 2).getBytes(StandardCharsets.UTF_8);
        int size = head.length + 2 + Math.max(0, parts.length - 1);
        for (int i = 0; i < parts.length; i++) size += frozenBytes(list.get(i), parts[i]).length;
        byte[] out = new byte[size];
        System.arraycopy(head, 0, out, 0, head.length);
        int at = head.length;
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) out[at++] = ',';
            byte[] part = list.get(i).bytes;
            System.arraycopy(part, 0, out, at, part.length);
            at += part.length;
        }
        out[at] = ']';
        out[at + 1] = '}';
        return out;
    }

    public boolean warm(long until) {
        for (int i = 0, n = roots.size(); i < n; i++) {
            Root r = roots.get(i);
            if (r.bytes != null) continue;
            if (System.nanoTime() >= until) return false;
            frozenBytes(r, frozen(r));
        }
        return true;
    }

    private JsonObject toJson(List<Root> roots) {
        JsonArray arr = new JsonArray();
        for (Root r : roots) arr.add(rootJson(r));
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        if (paletteW > 0) root.addProperty("paletteW", paletteW);
        root.addProperty("viewX", viewX);
        root.addProperty("viewY", viewY);
        root.addProperty("viewZoom", viewZoom);
        root.add("roots", arr);
        return root;
    }

    public static Script fromJson(JsonObject root) {
        Script s = new Script();
        if (root == null || !root.has("roots")) return s;
        if (root.has("paletteW")) s.paletteW = root.get("paletteW").getAsInt();
        if (root.has("viewX")) s.viewX = root.get("viewX").getAsDouble();
        if (root.has("viewY")) s.viewY = root.get("viewY").getAsDouble();
        if (root.has("viewZoom"))
            s.viewZoom = Math.max(0.1, Math.min(2.0, root.get("viewZoom").getAsDouble()));
        for (JsonElement re : root.getAsJsonArray("roots")) s.roots.add(readRoot(re.getAsJsonObject()));
        if (Json.num(root, "version") < VERSION) for (Root r : s.roots) unwrapPlural(r.chain);
        return s;
    }

    private static Root readRoot(JsonObject ro) {
        Root rt = new Root(ro.get("x").getAsDouble(), ro.get("y").getAsDouble(),
                ro.has("id") ? ro.get("id").getAsString() : null);
        rt.chain.addAll(readChain(ro.getAsJsonArray("chain")));
        rt.folded = ro.has("f") && ro.get("f").isJsonPrimitive() && ro.get("f").getAsBoolean();
        return rt;
    }

    private static final int VERSION = 2;

    private static final java.util.Set<String> WRAPPED_BEFORE_2 = java.util.Set.of(
            "set_variable_set_map_value/key", "set_variable_set_map_value/value",
            "if_variable_item_has_tag/value", "if_variable_map_has_key/key",
            "if_entity_is_standing_on_block/locations", "if_entity_has_custom_tag/tag_value");

    public static void unwrapPlural(List<Node> chain) {
        if (!Mapping.loaded()) return;
        for (Node n : chain) {
            String sid = serverId(n.action);
            Mapping.Act act = sid == null ? null : Mapping.action(sid);
            if (act != null) n.values.forEach((idx, list) -> {
                if (list.size() != 1 || !Value.ARRAY.equals(list.get(0).type)
                        || !WRAPPED_BEFORE_2.contains(sid + "/" + act.argNames.get(idx))) return;
                Value wrapped = list.remove(0);
                for (Value cell : wrapped.items) if (!cell.isBlank()) list.add(cell);
            });
            if (n.cond != null) unwrapPlural(List.of(n.cond));
            unwrapPlural(n.body);
        }
    }

    public int fingerprint() { return fingerprint(roots.size(), 0, roots.size()); }

    public int fingerprint(int h, int from, int to) {
        for (int i = from; i < to; i++) {
            Root r = roots.get(i);
            r.view = viewHash(r);
            h = h * 31 + r.view;
        }
        return h;
    }

    public static int viewHash(Root r) {
        int h = Double.hashCode(r.x) * 31 + Double.hashCode(r.y);
        return printHash(h * 31 + (r.hides() ? 1 : 0), r.chain);
    }

    private static int printHash(int h, List<Node> chain) {
        int size = chain.size();
        h = h * 31 + size;
        for (int i = 0; i < size; i++) h = printHash(h, chain.get(i));
        return h;
    }

    private static int printHash(int h, Node n) {
        h = (h * 31 + System.identityHashCode(n.action)) * 31 + (n.folded ? 1 : 0);
        if (!n.dynKeys.isEmpty()) h = h * 31 + n.dynKeys.hashCode();
        if (!n.dynMarkerKeys.isEmpty()) h = h * 31 + n.dynMarkerKeys.hashCode() + 1;
        if (n.raw != null) h = h * 31 + n.raw.hashCode();
        for (Map.Entry<Integer, List<Value>> e : n.values.entrySet()) {
            List<Value> list = e.getValue();
            h = h * 31 + e.getKey();
            for (int i = 0, size = list.size(); i < size; i++) h = h * 31 + list.get(i).print();
        }
        for (Map.Entry<Integer, String> e : n.markers.entrySet())
            h = (h * 31 + e.getKey()) * 31 + e.getValue().hashCode();
        if (!n.markerVars.isEmpty())
            for (Map.Entry<Integer, Value> e : n.markerVars.entrySet())
                h = (h * 31 + e.getKey()) * 31 + e.getValue().print();
        if (n.cond != null) h = printHash(h, n.cond);
        return n.body.isEmpty() ? h : printHash(h, n.body);
    }

    public static boolean unfoldTo(List<Node> chain, Node target) {
        for (Node n : chain) {
            if (n == target) return true;
            if (unfoldTo(n.body, target)) { n.folded = false; return true; }
        }
        return false;
    }

    public int codeHash() {
        int h = roots.size();
        for (Root r : roots) h = chainHash(h, r.chain);
        return h;
    }

    public int codeHashByView() {
        int h = roots.size();
        for (Root r : roots) {
            if (!r.coded || r.codedView != r.view) {
                r.codeBase = chainHash(0, r.chain);
                r.codeStep = chainHash(1, r.chain) - r.codeBase;
                r.codedView = r.view;
                r.coded = true;
            }
            h = h * r.codeStep + r.codeBase;
        }
        return h;
    }

    private static int chainHash(int h, List<Node> chain) {
        h = h * 31 + chain.size();
        for (Node n : chain) {
            h = h * 31 + System.identityHashCode(n.action);
            for (Map.Entry<Integer, List<Value>> e : n.values.entrySet()) {
                h = h * 31 + e.getKey();
                for (Value v : e.getValue()) h = h * 31 + v.hash();
            }
            for (Map.Entry<Integer, String> e : n.markers.entrySet())
                h = (h * 31 + e.getKey()) * 31 + e.getValue().hashCode();
            for (Map.Entry<Integer, Value> e : n.markerVars.entrySet())
                h = (h * 31 + e.getKey()) * 31 + e.getValue().hash();
            if (n.cond != null) h = chainHash(h, List.of(n.cond));
            h = chainHash(h, n.body);
        }
        return h;
    }

    public void save() {
        if (scratch) return;
        try {
            List<Root> parked = Collab.parked(this);
            Path path = home != null ? home : file(plot);
            List<Root> list = parked != null ? parked : roots;
            String shell = toJson(List.of()).toString();
            String[] parts = new String[list.size()];
            for (int i = 0; i < parts.length; i++) parts[i] = frozen(list.get(i));
            if (shell.equals(savedShell) && Arrays.equals(parts, savedParts) && path.equals(savedPath)
                    && Files.exists(path)) return;
            Json.write(path, joined(shell, list, parts));
            savedShell = shell;
            savedParts = parts;
            savedPath = path;
        } catch (IOException e) {
            XeroCode.LOG.error("[xerocode] save failed", e);
        }
    }

    public Path backup() {
        if (scratch) return null;
        try {
            Path from = file(plot);
            if (!Files.exists(from)) return null;
            Path dir = dir().resolve("backup");
            Files.createDirectories(dir);
            String stem = (plot == null || plot.isEmpty() ? "canvas" : plot) + "-"
                    + LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"));
            Path into = dir.resolve(stem + ".json");
            for (int i = 2; Files.exists(into) && i < 100; i++)
                into = dir.resolve(stem + "-" + i + ".json");
            Files.copy(from, into);
            return into;
        } catch (Exception e) {
            XeroCode.LOG.warn("[xerocode] полотно не забэкапилось", e);
            return null;
        }
    }

    public double lastRootX() {
        double max = 0;
        for (Root r : roots) max = Math.max(max, r.x);
        return max;
    }

    public static Script load(String plot) {
        adopt(plot);
        Script script = read(file(plot));
        script.plot = plot == null ? "" : plot;
        return script;
    }

    public static Script loadFrom(Path home, String plot) {
        Script script = read(home);
        script.plot = plot == null ? "" : plot;
        script.home = home;
        return script;
    }

    private static Script read(Path p) {
        if (!Files.exists(p)) return new Script();
        damaged = false;
        try {
            Script script = fromJson(Json.read(p));
            if (damaged) keepDamaged(p);
            return script;
        } catch (Exception e) {
            XeroCode.LOG.error("[xerocode] load failed", e);
            setAside = Json.setAside(p);
            if (setAside.isEmpty()) setAside = p.getFileName().toString();
            return new Script();
        }
    }

    private static void keepDamaged(Path p) {
        try {
            Path copy = p.resolveSibling(p.getFileName().toString().replace(".json", "")
                    + ".damaged-" + LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) + ".json");
            if (!Files.exists(copy)) Files.copy(p, copy);
        } catch (Exception e) {
            XeroCode.LOG.warn("[xerocode] копия повреждённого полотна не записалась", e);
        }
    }

    private static boolean damaged;
    private static String setAside = "";

    public static String takeSetAside() {
        String name = setAside;
        setAside = "";
        return name;
    }

    private static final List<String> LOST = new ArrayList<>();

    public static List<String> lostOnLoad() { return List.copyOf(LOST); }

    public static void forgetLost() { LOST.clear(); }

    private static void lost(String what) {
        if (LOST.contains(what) || LOST.size() >= 12) return;
        LOST.add(what);
        XeroCode.LOG.warn("[xerocode] полотно: не нашлось место для «{}»", what);
    }

    private static int plainIndex(String s) {
        if (s.isEmpty() || s.length() > 9) return -1;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return -1;
        }
        return Integer.parseInt(s);
    }

    private static String slotKey(Node n, int idx, int count, IntFunction<String> nameOf) {
        boolean fixedShape = n.invokes() || n.declares()
                || !n.dynKeys.isEmpty() || !n.dynMarkerKeys.isEmpty();
        if (fixedShape || idx < 0 || idx >= count) return String.valueOf(idx);
        String name = nameOf.apply(idx);
        return name == null || name.isBlank() || plainIndex(name) >= 0 ? String.valueOf(idx) : name;
    }

    private static String argKey(Node n, int idx) {
        List<Catalog.Arg> args = n.args();
        return slotKey(n, idx, args.size(), i -> args.get(i).purpose);
    }

    private static String settingKey(Node n, int idx) {
        List<Catalog.Setting> settings = n.settings();
        return slotKey(n, idx, settings.size(), i -> settings.get(i).label);
    }

    private static String serverId(Catalog.Action a) {
        String id = Mapping.actionId(a);
        if (id == null) id = Mapping.eventId(a);
        if (id == null) id = Mapping.elseCondId(a);
        return id;
    }

    private static JsonArray strings(List<String> list) {
        JsonArray arr = new JsonArray();
        for (String s : list) arr.add(s);
        return arr;
    }

    static JsonArray writeChain(List<Node> chain) {
        JsonArray arr = new JsonArray();
        for (Node n : chain) {
            JsonObject o = new JsonObject();
            o.addProperty("a", Catalog.keyOf(n.action));
            if (Catalog.namesakes(n.action).size() > 1 && n.action.subcategory != null)
                o.addProperty("u", n.action.subcategory);
            String sid = Mapping.loaded() ? serverId(n.action) : null;
            if (sid != null) o.addProperty("sid", sid);
            if (!n.values.isEmpty()) {
                JsonObject vals = new JsonObject();
                n.values.forEach((idx, list) -> {
                    if (list.isEmpty()) return;
                    JsonArray la = new JsonArray();
                    for (Value v : list) la.add(v.toJson());
                    vals.add(argKey(n, idx), la);
                });
                if (!vals.isEmpty()) o.add("v", vals);
            }
            if (!n.markers.isEmpty()) {
                JsonObject mk = new JsonObject();
                n.markers.forEach((idx, opt) -> mk.addProperty(settingKey(n, idx), opt));
                o.add("m", mk);
            }
            if (!n.markerVars.isEmpty()) {
                JsonObject mv = new JsonObject();
                n.markerVars.forEach((idx, v) -> mv.add(settingKey(n, idx), v.toJson()));
                o.add("mv", mv);
            }
            if (n.cond != null) o.add("c", writeChain(List.of(n.cond)).get(0));
            if (!n.body.isEmpty()) o.add("b", writeChain(n.body));
            if (n.folded && !n.body.isEmpty()) o.addProperty("f", true);
            if (n.raw != null && !n.raw.isEmpty()) o.add("r", n.raw);
            if (!n.dynKeys.isEmpty()) o.add("dk", strings(n.dynKeys));
            if (!n.dynMarkerKeys.isEmpty()) o.add("dm", strings(n.dynMarkerKeys));
            arr.add(o);
        }
        return arr;
    }

    private record Moved(String key, int[] args, Predicate<JsonObject> applies) {}

    private static final String VARIABLE = "Действие с переменной|";

    private static final Map<String, Moved> MOVED = Map.of(
            VARIABLE + "Распаковать список",
            new Moved(VARIABLE + "Разложить список", new int[]{1, 0}, o -> true),
            VARIABLE + "Получить список хранимых зачарований предмета",
            new Moved(VARIABLE + "Получить хранимые зачарования предмета", null, o -> true),
            VARIABLE + "Объединить словари",
            new Moved(VARIABLE + "Объединить словари (старое)", null,
                    o -> o.has("v") && o.getAsJsonObject("v").has("2")),
            VARIABLE + "Очистить переменные",
            new Moved(VARIABLE + "Очистить переменные по имени", null, o -> o.has("m")),
            VARIABLE + "Очистить переменные (по именам)",
            new Moved(VARIABLE + "Очистить переменные по имени", null, o -> true),
            VARIABLE + "Получить результат рейкаста",
            new Moved(VARIABLE + "Получить результат рейкаста (старое)", null, o -> true),
            VARIABLE + "Получить значение словаря (старое)",
            new Moved(VARIABLE + "Получить значения словаря", null, o -> true));

    private static Moved moved(JsonObject o, String key) {
        if (o.has("sid")) return null;
        Moved m = MOVED.get(key);
        return m != null && m.applies().test(o) ? m : null;
    }

    private static Catalog.Action retiredBySid(Catalog.Action a, String sid) {
        if (a.deprecated) return a;
        Catalog.Action bySid = a.category != null && a.category.isEvent()
                ? Mapping.event(sid) : Mapping.catalogAction(Mapping.action(sid));
        return bySid != null && bySid != a && !Catalog.namesakes(a).contains(bySid) ? bySid : a;
    }

    private static Catalog.Action byServerId(String sid, boolean branch, boolean event) {
        if (branch) {
            Catalog.Action a = Mapping.elseFor(sid);
            if (a != null) return a;
        }
        if (event) return Mapping.event(sid);
        Mapping.Act act = Mapping.action(sid);
        Catalog.Action a = Mapping.catalogAction(act);
        return a != null ? a : Mapping.event(sid);
    }

    private static boolean eventKey(String key) {
        int bar = key.indexOf('|');
        Catalog.Category c = bar < 0 ? null : Catalog.category(key.substring(0, bar));
        return c != null && c.isEvent();
    }

    private static Catalog.Action namesake(Catalog.Action a, JsonObject o, String sid) {
        if (o.has("u")) return Catalog.namesake(a, o.get("u").getAsString());
        if (o.has("v") && o.get("v").isJsonObject()) {
            java.util.Set<String> keys = o.getAsJsonObject("v").keySet();
            Catalog.Action best = null;
            int most = 0;
            for (Catalog.Action other : Catalog.namesakes(a)) {
                int hit = 0;
                for (Catalog.Arg arg : other.args) if (keys.contains(arg.purpose)) hit++;
                if (hit > most) { most = hit; best = other; }
            }
            if (best != null) return best;
        }
        Catalog.Action bySid = sid == null ? null : Mapping.catalogAction(Mapping.action(sid));
        return bySid != null && Catalog.namesakes(a).contains(bySid) ? bySid : a;
    }

    private static int argIndex(Node n, String key, int[] remap) {
        List<Catalog.Arg> args = n.action.args;
        int num = plainIndex(key);
        if (num >= 0) {
            if (remap != null) num = num < remap.length ? remap[num] : -1;
            return num >= 0 && (!n.dynKeys.isEmpty() || num < args.size()) ? num : -1;
        }
        for (int i = 0; i < args.size(); i++)
            if (key.equals(args.get(i).purpose)) return i;
        if (!n.dynKeys.isEmpty()) return n.dynKeys.indexOf(key);
        int renamed = Mapping.renamedArg(n.action, key);
        return renamed < args.size() ? renamed : -1;
    }

    private static int settingIndex(Node n, String key) {
        int num = plainIndex(key);
        if (num >= 0) return num < n.settings().size() || num < n.dynMarkerKeys.size() ? num : -1;
        int index = n.settingIndex(key);
        if (index >= 0 || !n.dynMarkerKeys.isEmpty()) return index;
        int renamed = Mapping.renamedSetting(n.action, key);
        return renamed < n.action.settings.size() ? renamed : -1;
    }

    private static void readSlots(JsonObject o, String field, Node n, ToIntFunction<String> index,
                                  ObjIntConsumer<JsonElement> put) {
        if (!o.has(field)) return;
        JsonObject slots = o.getAsJsonObject(field);
        for (String k : slots.keySet()) {
            int idx = index.applyAsInt(k);
            if (idx < 0) lost(n.action.name + " · " + k);
            else put.accept(slots.get(k), idx);
        }
    }

    private static void readStrings(JsonObject o, String field, List<String> into) {
        if (o.has(field)) for (JsonElement k : o.getAsJsonArray(field)) into.add(k.getAsString());
    }

    static List<Node> readChain(JsonArray arr) {
        List<Node> out = new ArrayList<>();
        for (JsonElement e : arr) {
            try {
                Node n = readNode(e.getAsJsonObject());
                if (n != null) out.add(n);
            } catch (RuntimeException ex) {
                XeroCode.LOG.warn("[xerocode] блок полотна не прочитался", ex);
                damaged = true;
                String name = e.isJsonObject() ? Json.str(e.getAsJsonObject(), "a") : "";
                lost(name.isEmpty() ? "блок без имени" : name);
            }
        }
        return out;
    }

    private static Node readNode(JsonObject o) {
        String key = o.get("a").getAsString();
        String sid = o.has("sid") ? o.get("sid").getAsString() : null;
        Moved move = moved(o, key);
        if (move != null) key = move.key();
        Catalog.Action a = Catalog.byKey(key);
        boolean branch = key.startsWith(Catalog.ELSE_CATEGORY + "|");
        if (a != null && sid != null && !branch) a = retiredBySid(a, sid);
        if (a == null && sid != null) a = byServerId(sid, branch, eventKey(key));
        if (a != null && Catalog.namesakes(a).size() > 1) a = namesake(a, o, sid);
        if (a == null) {
            a = Catalog.unknownAction(sid == null ? key : sid);
            lost(key);
            if (a == null) return null;
        }
        Node n = new Node(a);
        readStrings(o, "dk", n.dynKeys);
        readStrings(o, "dm", n.dynMarkerKeys);
        int[] remap = move == null ? null : move.args();
        readSlots(o, "v", n, k -> argIndex(n, k, remap), (el, idx) -> {
            List<Value> list = n.valuesOf(idx);
            String argType = n.dynKeys.isEmpty() && idx < n.action.args.size()
                    ? n.action.args.get(idx).type : "Любое значение";
            for (JsonElement ve : el.getAsJsonArray()) {
                if (ve.isJsonPrimitive()) list.add(Value.fromLegacy(ve.getAsString(), argType));
                else if (ve.isJsonObject()) list.add(Value.fromJson(ve.getAsJsonObject()));
            }
        });
        readSlots(o, "m", n, k -> settingIndex(n, k),
                (el, idx) -> n.markers.put(idx,
                        Mapping.currentOption(n.action, idx, el.getAsString())));
        readSlots(o, "mv", n, k -> settingIndex(n, k),
                (el, idx) -> n.markerVars.put(idx, Value.fromJson(el.getAsJsonObject())));
        if (o.has("c") && o.get("c").isJsonObject()) {
            JsonArray one = new JsonArray();
            one.add(o.getAsJsonObject("c"));
            List<Node> read = readChain(one);
            if (!read.isEmpty()) n.cond = read.get(0);
        }
        if (o.has("b")) n.body.addAll(readChain(o.getAsJsonArray("b")));
        if (o.has("f") && o.get("f").isJsonPrimitive()) n.folded = o.get("f").getAsBoolean();
        if (o.has("r") && o.get("r").isJsonObject()) n.raw = o.getAsJsonObject("r");
        if (n.cond == null && Mapping.loaded() && Mapping.hasConditional(n.action))
            Importer.adoptConditional(n);
        return n;
    }
}
