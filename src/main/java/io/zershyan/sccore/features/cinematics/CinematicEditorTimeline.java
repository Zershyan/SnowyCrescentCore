package io.zershyan.sccore.features.cinematics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.zershyan.sccore.features.cinematics.CinematicEditorFields.Kind;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class CinematicEditorTimeline {
    public static final List<Kind> ADD_TRACKS = List.of(Kind.PLAYER_POSE, Kind.PLAYER_ANIMATION, Kind.NPC, Kind.VIRTUAL, Kind.EVENTS, Kind.VISUALS);

    private CinematicEditorTimeline() {
    }

    public enum Lane {
        SHOTS("shots", Kind.SHOT), CAMERA_KEYS("keys", Kind.CAMERA_KEY), POSES("keys", Kind.POSE_KEY), CLIPS("clips", Kind.CLIP),
        NPC_POSES("keys", Kind.NPC_KEY), NPC_ACTIONS("actions", Kind.NPC_ACTION), EVENTS("events", Kind.EVENT),
        OVERLAYS("overlays", Kind.OVERLAY), SUBTITLES("subtitles", Kind.SUBTITLE), SHAKES("shakes", Kind.SHAKE), SOUNDS("sounds", Kind.SOUND),
        PARTICLES("particles", Kind.PARTICLES), ENVIRONMENT("environment", Kind.ENVIRONMENT);

        final String key;
        final Kind kind;
        Lane(String key, Kind kind) { this.key = key; this.kind = kind; }
        public Kind kind() { return kind; }
    }

    public record Ref(int track, int shot, @Nullable Lane lane, int index) {
        public static final Ref SCENE = new Ref(-1, -1, null, -1);
        public static Ref track(int track) { return new Ref(track, -1, null, -1); }
        public static Ref item(Row row, int index) { return new Ref(row.track, row.shot, row.lane, index); }
        public static Ref shot(int track, int shot) { return new Ref(track, -1, Lane.SHOTS, shot); }
    }

    public record Row(int track, int shot, Kind kind, @Nullable Lane lane, String label, List<Span> spans) {
        public Ref ref() { return track < 0 ? Ref.SCENE : lane == Lane.CAMERA_KEYS ? Ref.shot(track, shot) : Ref.track(track); }
    }

    public record Span(Ref ref, int start, int end) {
        public boolean point() { return end < 0; }
    }

    public static List<Row> rows(JsonObject scene) {
        var rows = new ArrayList<Row>();
        rows.add(new Row(-1, -1, Kind.SCENE, null, "", List.of()));
        var tracks = scene.getAsJsonArray("tracks");
        for (int i = 0; i < tracks.size(); i++) {
            var track = tracks.get(i).getAsJsonObject();
            Kind kind = kind(track);
            String role = track.has("role") ? track.get("role").getAsString() : "";
            switch (kind) {
                case CAMERA -> {
                    rows.add(row(track, i, -1, kind, Lane.SHOTS, role));
                    var shots = track.getAsJsonArray("shots");
                    for (int j = 0; j < shots.size(); j++) rows.add(row(shots.get(j).getAsJsonObject(), i, j, Kind.SHOT, Lane.CAMERA_KEYS, Integer.toString(j + 1)));
                }
                case PLAYER_POSE -> rows.add(row(track, i, -1, kind, Lane.POSES, role));
                case PLAYER_ANIMATION -> rows.add(row(track, i, -1, kind, Lane.CLIPS, role));
                case NPC -> {
                    rows.add(row(track, i, -1, kind, Lane.NPC_POSES, role));
                    rows.add(row(track, i, -1, Kind.NPC_ACTION, Lane.NPC_ACTIONS, role));
                }
                case VIRTUAL -> {
                    rows.add(row(track, i, -1, kind, Lane.POSES, role));
                    if ("player".equals(track.get("model").getAsString())) rows.add(row(track, i, -1, Kind.CLIP, Lane.CLIPS, role));
                }
                case EVENTS -> rows.add(row(track, i, -1, kind, Lane.EVENTS, role));
                case VISUALS -> {
                    for (Lane lane : List.of(Lane.OVERLAYS, Lane.SUBTITLES, Lane.SHAKES, Lane.SOUNDS, Lane.PARTICLES, Lane.ENVIRONMENT)) {
                        rows.add(row(track, i, -1, lane.kind, lane, role));
                    }
                }
                default -> throw new IllegalArgumentException("无效的过场轨道");
            }
        }
        return List.copyOf(rows);
    }

    private static Row row(JsonObject parent, int track, int shot, Kind kind, Lane lane, String label) {
        var entries = parent.getAsJsonArray(lane.key);
        var spans = new ArrayList<Span>();
        if (entries != null) {
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.get(i).getAsJsonObject();
                var ref = new Ref(track, shot, lane, i);
                spans.add(lane.kind.point() ? new Span(ref, value(entry, "tick"), -1)
                        : new Span(ref, value(entry, "start"), value(entry, "end")));
            }
        }
        return new Row(track, shot, kind, lane, label, List.copyOf(spans));
    }

    public static Kind kind(JsonObject scene, Ref ref) {
        if (ref.track < 0) return Kind.SCENE;
        if (ref.lane != null) return ref.lane.kind;
        return kind(track(scene, ref.track));
    }

    private static Kind kind(JsonObject track) { return Kind.track(track.get("type").getAsString()); }
    private static JsonObject track(JsonObject scene, int index) { return scene.getAsJsonArray("tracks").get(index).getAsJsonObject(); }
    static int value(JsonObject object, String key) { return object.get(key).getAsInt(); }

    public static JsonObject get(JsonObject scene, Ref ref) {
        if (ref.track < 0) return scene;
        if (ref.lane == null) return track(scene, ref.track);
        return entries(scene, ref, false).get(ref.index).getAsJsonObject();
    }

    private static JsonArray entries(JsonObject scene, Ref ref, boolean create) {
        var track = track(scene, ref.track);
        var parent = ref.shot < 0 ? track : track.getAsJsonArray("shots").get(ref.shot).getAsJsonObject();
        Lane lane = java.util.Objects.requireNonNull(ref.lane);
        var entries = parent.getAsJsonArray(lane.key);
        if (entries != null) return entries;
        var array = new JsonArray();
        if (create) parent.add(lane.key, array);
        return array;
    }

    public static Ref capture(JsonObject scene, int shotIndex, int tick, Map<String, String> values) {
        var tracks = scene.getAsJsonArray("tracks");
        for (int i = 0; i < tracks.size(); i++) {
            if (kind(track(scene, i)) != Kind.CAMERA) continue;
            var row = new Row(i, shotIndex, Kind.SHOT, Lane.CAMERA_KEYS, "", List.of());
            var entries = entries(scene, Ref.item(row, -1), false);
            for (int j = 0; j < entries.size(); j++) {
                if (value(entries.get(j).getAsJsonObject(), "tick") == tick) return apply(scene, Ref.item(row, j), values);
            }
            return apply(scene, add(scene, row, tick, null), values);
        }
        throw new IllegalArgumentException("camera");
    }

    public static Ref move(JsonObject scene, Ref ref, int tick) {
        var item = get(scene, ref);
        var kind = kind(scene, ref);
        if (kind.point()) item.addProperty("tick", tick);
        else if (kind.interval()) {
            int start = value(item, "start");
            int end = value(item, "end");
            if (kind == Kind.SHOT && ref.index == 0) throw new IllegalArgumentException("start");
            item.addProperty("start", tick);
            if (kind != Kind.SHOT) item.addProperty("end", Math.addExact(tick, end - start));
        } else return ref;
        return normalize(scene, ref, item);
    }

    public static Ref apply(JsonObject scene, Ref ref, Map<String, String> values) {
        var item = get(scene, ref);
        var kind = kind(scene, ref);
        int previousEnd = kind == Kind.SHOT ? value(item, "end") : -1;
        for (var field : kind.fields()) if (values.containsKey(field.key())) field.write(item, values.get(field.key()));
        if (kind == Kind.SCENE && values.containsKey("options.hud")) item.getAsJsonObject("options").remove("hide_hud");
        if (kind == Kind.SHOT && "camera".equals(values.get("perspective"))) {
            var keys = item.getAsJsonArray("keys");
            if (keys == null || keys.isEmpty()) {
                var first = Kind.CAMERA_KEY.defaults();
                first.addProperty("tick", value(item, "start"));
                var path = new JsonArray();
                path.add(first);
                item.add("keys", path);
            }
        }
        if (kind == Kind.SHOT) relabelEndKey(item, previousEnd, value(item, "end"));
        if (kind == Kind.SHOT && item.has("aim")) {
            var aim = item.getAsJsonObject("aim");
            if (!aim.has("point") && !aim.has("role")) item.remove("aim");
        }
        if (kind == Kind.SHOT && item.has("space") && !"actor".equals(item.getAsJsonObject("space").get("kind").getAsString())) {
            item.getAsJsonObject("space").remove("role");
        }
        return normalize(scene, ref, item);
    }

    private static Ref normalize(JsonObject scene, Ref ref, JsonObject item) {
        if (ref.track < 0) {
            var camera = findCamera(scene);
            var shots = camera.getAsJsonArray("shots");
            shots.get(shots.size() - 1).getAsJsonObject().addProperty("end", value(scene, "duration_ticks"));
            return ref;
        }
        if (ref.lane == null) return ref;
        var entries = entries(scene, ref, false);
        if (ref.lane == Lane.SHOTS) {
            int start = value(item, "start");
            int end = value(item, "end");
            if (ref.index > 0) changeEnd(entries.get(ref.index - 1).getAsJsonObject(), start);
            relabelFirstKey(item, start);
            if (ref.index + 1 < entries.size()) {
                var next = entries.get(ref.index + 1).getAsJsonObject();
                next.addProperty("start", end);
                relabelFirstKey(next, end);
            }
            return ref;
        }
        sort(entries, ref.lane.kind.point() ? "tick" : "start");
        return new Ref(ref.track, ref.shot, ref.lane, identityIndex(entries, item));
    }

    private static void changeEnd(JsonObject shot, int tick) {
        relabelEndKey(shot, value(shot, "end"), tick);
        shot.addProperty("end", tick);
    }

    private static void relabelEndKey(JsonObject shot, int previous, int tick) {
        var keys = shot.getAsJsonArray("keys");
        if (keys == null || keys.size() <= 1 || previous == tick) return;
        var last = keys.get(keys.size() - 1).getAsJsonObject();
        if (value(last, "tick") == previous) last.addProperty("tick", tick);
    }

    private static void relabelFirstKey(JsonObject shot, int tick) {
        var keys = shot.getAsJsonArray("keys");
        if (keys != null && !keys.isEmpty()) keys.get(0).getAsJsonObject().addProperty("tick", tick);
    }

    private static JsonObject findCamera(JsonObject scene) {
        for (var track : scene.getAsJsonArray("tracks")) if (kind(track.getAsJsonObject()) == Kind.CAMERA) return track.getAsJsonObject();
        throw new IllegalArgumentException("camera");
    }

    public static Ref addTrack(JsonObject scene, Kind kind) {
        if (!ADD_TRACKS.contains(kind)) throw new IllegalArgumentException("type");
        var tracks = scene.getAsJsonArray("tracks");
        var result = kind.defaults();
        for (var existing : tracks) {
            if ((kind == Kind.VISUALS || kind == Kind.EVENTS) && kind(existing.getAsJsonObject()) == kind) throw new IllegalArgumentException("type");
        }
        if (result.has("role")) {
            String base = result.get("role").getAsString();
            String role = base;
            for (int i = 2; hasRole(tracks, role); i++) role = base + i;
            result.addProperty("role", role);
        }
        Lane lane = switch (kind) {
            case PLAYER_POSE, VIRTUAL -> Lane.POSES;
            case PLAYER_ANIMATION -> Lane.CLIPS;
            case NPC -> Lane.NPC_POSES;
            case EVENTS -> Lane.EVENTS;
            case VISUALS -> Lane.OVERLAYS;
            default -> throw new IllegalArgumentException("type");
        };
        tracks.add(result);
        add(scene, new Row(tracks.size() - 1, -1, kind, lane, "", List.of()), 0, null);
        return Ref.track(tracks.size() - 1);
    }

    private static boolean hasRole(JsonArray tracks, String role) {
        for (var track : tracks) {
            var tag = track.getAsJsonObject().get("role");
            if (tag != null && role.equals(tag.getAsString())) return true;
        }
        return false;
    }

    public static Ref add(JsonObject scene, Row row, int tick, @Nullable JsonObject copy) {
        var lane = row.lane;
        if (lane == null) throw new IllegalArgumentException("type");
        if (lane == Lane.SHOTS) return split(scene, row.track, tick);
        var ref = new Ref(row.track, row.shot, lane, -1);
        var items = entries(scene, ref, true);
        var item = copy == null ? lane.kind.defaults() : copy.deepCopy();
        if (lane.kind.point()) item.addProperty("tick", tick);
        else {
            int length = value(item, "end") - value(item, "start");
            int end = Math.min(value(scene, "duration_ticks"), tick + length);
            for (var entry : items) {
                int next = value(entry.getAsJsonObject(), "start");
                if (next > tick) end = Math.min(end, next);
            }
            item.addProperty("start", tick);
            item.addProperty("end", end);
        }
        items.add(item);
        return normalize(scene, ref, item);
    }

    private static Ref split(JsonObject scene, int index, int tick) {
        var shots = track(scene, index).getAsJsonArray("shots");
        for (int i = 0; i < shots.size(); i++) {
            var shot = shots.get(i).getAsJsonObject();
            int end = value(shot, "end");
            if (tick <= value(shot, "start") || tick >= end) continue;
            var next = shot.deepCopy();
            next.remove("transition");
            var keys = shot.getAsJsonArray("keys");
            if (keys != null && !keys.isEmpty()) splitKeys(shot, next, keys, tick);
            shot.addProperty("end", tick);
            next.addProperty("start", tick);
            var rebuilt = new JsonArray();
            for (int j = 0; j < shots.size(); j++) {
                rebuilt.add(shots.get(j));
                if (j == i) rebuilt.add(next);
            }
            track(scene, index).add("shots", rebuilt);
            return Ref.shot(index, i + 1);
        }
        throw new IllegalArgumentException("start");
    }

    private static void splitKeys(JsonObject shot, JsonObject next, JsonArray keys, int tick) {
        var left = new JsonArray();
        var right = new JsonArray();
        JsonElement boundary = null;
        for (var element : keys) {
            int at = value(element.getAsJsonObject(), "tick");
            if (at < tick) left.add(element);
            else if (at > tick) right.add(element);
            else boundary = element;
        }
        if (boundary == null) {
            var sampled = CinematicSampler.cameraKey(CinematicCodecs.SHOT.parse(JsonOps.INSTANCE, shot).getOrThrow(), tick);
            boundary = CinematicCodecs.CAMERA_KEY.encodeStart(JsonOps.INSTANCE, sampled).getOrThrow();
        }
        var nextKeys = new JsonArray();
        nextKeys.add(boundary.deepCopy());
        nextKeys.addAll(right);
        left.add(boundary);
        shot.add("keys", left);
        next.add("keys", nextKeys);
    }

    public static Ref remove(JsonObject scene, Ref ref) {
        if (ref.track < 0) throw new IllegalArgumentException("type");
        if (ref.lane == null) {
            if (kind(scene, ref) == Kind.CAMERA) throw new IllegalArgumentException("type");
            scene.getAsJsonArray("tracks").remove(ref.track);
            return Ref.SCENE;
        }
        var items = entries(scene, ref, false);
        if (ref.lane == Lane.SHOTS) {
            if (items.size() == 1) throw new IllegalArgumentException("start");
            var shot = get(scene, ref);
            if (ref.index > 0) items.get(ref.index - 1).getAsJsonObject().addProperty("end", value(shot, "end"));
            else {
                var next = items.get(1).getAsJsonObject();
                next.remove("transition");
                next.addProperty("start", 0);
                relabelFirstKey(next, 0);
            }
        }
        items.remove(ref.index);
        return ref.lane == Lane.CAMERA_KEYS ? Ref.shot(ref.track, ref.shot) : Ref.track(ref.track);
    }

    private static void sort(JsonArray source, String by) {
        var list = new ArrayList<JsonElement>(source.size());
        source.forEach(list::add);
        list.sort(Comparator.comparingInt(element -> value(element.getAsJsonObject(), by)));
        for (int i = 0; i < list.size(); i++) source.set(i, list.get(i));
    }

    private static int identityIndex(JsonArray entries, JsonElement item) {
        for (int i = 0; i < entries.size(); i++) if (entries.get(i) == item) return i;
        return -1;
    }
}
