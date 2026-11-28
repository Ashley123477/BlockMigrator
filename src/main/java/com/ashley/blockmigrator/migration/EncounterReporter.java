package com.ashley.blockmigrator.migration;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Tracks which legacy ids are actually encountered in real chunks, per id and per class, with
 * bounded per-id chunk samples. This is the core of the "migrate the strong mappings, then review
 * only the held-back ids that actually exist in the world" strategy.
 *
 * <p>Concurrency: chunk loads run on multiple IO threads; all state here is concurrent-safe and
 * all detail structures are bounded:
 *
 * <ul>
 *   <li>at most {@link #MAX_TRACKED_IDS} distinct ids are tracked (overflow is counted, not stored),
 *   <li>at most {@code maxChunkSamples} chunk samples per id,
 *   <li>at most {@link #MAX_SECTIONS_PER_CHUNK_SAMPLE} sections per chunk sample.
 * </ul>
 */
public final class EncounterReporter {
    /** Hard cap on distinct tracked ids to bound memory. */
    public static final int MAX_TRACKED_IDS = 20_000;
    /** Sections per chunk sample beyond which we stop recording (total per-chunk count stays exact). */
    public static final int MAX_SECTIONS_PER_CHUNK_SAMPLE = 64;

    /** One affected chunk: dimension + coordinates + section Y list (sampled). */
    public record ChunkSample(String dimension, int x, int z, List<Integer> sections, long occurrences) {}

    /** One tracked legacy id and everything observed about it. */
    public static final class EncounterRecord {
        private final String id;
        private final MigrationClass classification;
        private final String policy; // REPORT / ABORT_CHUNK / REPLACE_WITH_FALLBACK / MIGRATED / null
        private final String packId;
        private final Map<String, Object> metadata;
        private final LongAdder occurrences = new LongAdder();
        private final AtomicBoolean migratedSeen = new AtomicBoolean();
        private final ReentrantLock sampleLock = new ReentrantLock();
        private final List<ChunkSample> samples = new ArrayList<>();
        private long truncatedSamples = 0;

        EncounterRecord(String id, MigrationClass classification, String policy, String packId, Map<String, Object> metadata) {
            this.id = id;
            this.classification = classification;
            this.policy = policy;
            this.packId = packId;
            this.metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        }

        void addOccurrence(int count, ChunkSample sample, int maxChunkSamples) {
            occurrences.add(count);
            if (sample == null) {
                return;
            }
            sampleLock.lock();
            try {
                if (samples.size() < maxChunkSamples) {
                    samples.add(sample);
                } else {
                    truncatedSamples++;
                }
            } finally {
                sampleLock.unlock();
            }
        }

        void noteMigrated() {
            migratedSeen.set(true);
        }

        public String id() {
            return id;
        }

        public MigrationClass classification() {
            return classification;
        }

        public String policy() {
            return policy;
        }

        public String packId() {
            return packId;
        }

        public Map<String, Object> metadata() {
            return metadata;
        }

        public long occurrences() {
            return occurrences.sum();
        }

        public boolean migratedSeen() {
            return migratedSeen.get();
        }

        public List<ChunkSample> samples() {
            sampleLock.lock();
            try {
                return List.copyOf(samples);
            } finally {
                sampleLock.unlock();
            }
        }

        public long truncatedSamples() {
            sampleLock.lock();
            try {
                return truncatedSamples;
            } finally {
                sampleLock.unlock();
            }
        }
    }

    private final ConcurrentHashMap<String, EncounterRecord> byId = new ConcurrentHashMap<>();
    private final LongAdder overflowIds = new LongAdder();
    private final int maxChunkSamples;

    public EncounterReporter(int maxChunkSamples) {
        this.maxChunkSamples = maxChunkSamples;
    }

    /**
     * Records an encounter of a legacy id.
     *
     * @param sample may be null when no chunk context is available
     * @param count how many serialized states of this id were seen (usually 1 per palette entry)
     */
    public void record(
            String id,
            MigrationClass cls,
            String policy,
            String packId,
            Map<String, Object> metadata,
            int count,
            ChunkSample sample,
            boolean migrated) {
        EncounterRecord record =
                byId.computeIfAbsent(id, k -> {
                    if (byId.size() >= MAX_TRACKED_IDS) {
                        return null; // overflow; counted separately
                    }
                    return new EncounterRecord(id, cls, policy, packId, metadata);
                });
        if (record == null) {
            overflowIds.increment();
            return;
        }
        record.addOccurrence(count, sample, maxChunkSamples);
        if (migrated) {
            record.noteMigrated();
        }
    }

    /** Number of distinct ids tracked. */
    public int trackedIdCount() {
        return byId.size();
    }

    /** Distinct tracked ids carrying the given classification (e.g. {@code GLOBAL_MISSING}). */
    public int idCountForClass(MigrationClass cls) {
        int n = 0;
        for (EncounterRecord r : byId.values()) {
            if (r.classification() == cls) {
                n++;
            }
        }
        return n;
    }

    public long overflowIdCount() {
        return overflowIds.sum();
    }

    public EncounterRecord record(String id) {
        return byId.get(id);
    }

    /** All records grouped by classification, each sorted by occurrences desc then id. */
    public Map<MigrationClass, List<EncounterRecord>> groupedByClass() {
        Map<MigrationClass, List<EncounterRecord>> out = new TreeMap<>();
        for (EncounterRecord r : byId.values()) {
            out.computeIfAbsent(r.classification(), c -> new ArrayList<>()).add(r);
        }
        for (List<EncounterRecord> list : out.values()) {
            list.sort(Comparator.comparingLong(EncounterRecord::occurrences).reversed()
                    .thenComparing(EncounterRecord::id));
        }
        return out;
    }

    // ------------------------------------------------------------------
    // JSON report
    // ------------------------------------------------------------------

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Builds the JSON object for the "encounters" section of the migration report. */
    public JsonObject toJson() {
        JsonObject root = new JsonObject();
        JsonObject byClass = new JsonObject();
        for (Map.Entry<MigrationClass, List<EncounterRecord>> e : groupedByClass().entrySet()) {
            JsonArray arr = new JsonArray();
            long idTotal = 0;
            long blockTotal = 0;
            for (EncounterRecord r : e.getValue()) {
                JsonObject o = new JsonObject();
                o.addProperty("id", r.id());
                o.addProperty("classification", r.classification().name());
                if (r.policy() != null) {
                    o.addProperty("policy", r.policy());
                }
                if (r.packId() != null) {
                    o.addProperty("pack", r.packId());
                }
                o.addProperty("occurrences", r.occurrences());
                if (r.migratedSeen()) {
                    o.addProperty("migrated", true);
                }
                if (!r.metadata().isEmpty()) {
                    o.add("metadata", toJsonElement(r.metadata()));
                }
                JsonArray chunks = new JsonArray();
                for (ChunkSample s : r.samples()) {
                    JsonObject c = new JsonObject();
                    c.addProperty("dimension", s.dimension());
                    c.addProperty("x", s.x());
                    c.addProperty("z", s.z());
                    JsonArray secs = new JsonArray();
                    for (int sec : s.sections()) {
                        secs.add(sec);
                    }
                    c.add("sections", secs);
                    c.addProperty("occurrences", s.occurrences());
                    chunks.add(c);
                }
                o.add("chunks", chunks);
                if (r.truncatedSamples() > 0) {
                    o.addProperty("chunks_truncated", r.truncatedSamples());
                }
                arr.add(o);
                idTotal++;
                blockTotal += r.occurrences();
            }
            JsonObject summary = new JsonObject();
            summary.addProperty("ids", idTotal);
            summary.addProperty("block_occurrences", blockTotal);
            summary.add("entries", arr);
            byClass.add(e.getKey().name(), summary);
        }
        root.add("by_class", byClass);
        root.addProperty("tracked_ids", byId.size());
        if (overflowIds.sum() > 0) {
            root.addProperty("overflow_ids", overflowIds.sum());
        }
        return root;
    }

    static JsonElement toJsonElement(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof String s) {
            return new com.google.gson.JsonPrimitive(s);
        }
        if (o instanceof Boolean b) {
            return new com.google.gson.JsonPrimitive(b);
        }
        if (o instanceof Double d) {
            return new com.google.gson.JsonPrimitive(d);
        }
        if (o instanceof Map<?, ?> m) {
            JsonObject jo = new JsonObject();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                JsonElement v = toJsonElement(e.getValue());
                if (v != null) {
                    jo.add(String.valueOf(e.getKey()), v);
                }
            }
            return jo;
        }
        if (o instanceof List<?> l) {
            JsonArray ja = new JsonArray();
            for (Object el : l) {
                JsonElement v = toJsonElement(el);
                if (v != null) {
                    ja.add(v);
                }
            }
            return ja;
        }
        return new com.google.gson.JsonPrimitive(String.valueOf(o));
    }

    /** Writes the full encounter report file (used by /report and server-stop). */
    public String renderReport(MigrationStatistics stats, String mcVersion, String neoVersion, List<Map<String, Object>> packSummaries) {
        JsonObject root = new JsonObject();
        root.addProperty("generated", java.time.Instant.now().toString());
        root.addProperty("minecraft_version", mcVersion);
        root.addProperty("neoforge_version", neoVersion);
        root.addProperty("chunks_inspected", stats.chunksInspected());
        root.addProperty("chunks_changed", stats.chunksChanged());
        root.addProperty("sections_changed", stats.sectionsChanged());
        root.addProperty("palette_entries_transformed", stats.paletteEntriesTransformed());
        root.addProperty("block_positions_transformed", stats.blockPositionsTransformed());
        root.addProperty("fast_path_sections", stats.sectionsFastPath());
        root.addProperty("repacked_sections", stats.sectionsRepacked());
        root.addProperty("unrecognized_encounters", stats.unrecognizedEncounters());
        root.addProperty("held_back_encounters", stats.heldBackEncounters());
        root.addProperty("global_missing_ids", stats.encounters() == null
                ? 0
                : stats.encounters().idCountForClass(MigrationClass.GLOBAL_MISSING));
        root.addProperty("global_missing_occurrences", stats.globalMissingOccurrences());
        root.addProperty("global_missing_note",
                "GLOBAL_MISSING ids are absent from the current registry and claimed by no "
                        + "migration rule or held-back entry; 1.21.1 decodes them to air on "
                        + "chunk load. global_missing_occurrences counts palette block positions (not palette entries). "
                        + "Per-id encounters also include FramedBlocks material slots, counted separately in "
                        + "framed_missing_material_slots; a frame can have two material slots. "
                        + "Detection is on-load only: ids from chunks Minecraft never loaded "
                        + "cannot be reported.");
        root.addProperty("errors", stats.errors());
        root.addProperty("framed_materials_migrated", stats.framedMaterialsMigrated());
        root.addProperty("framed_missing_material_slots", stats.framedMissingMaterialSlots());
        root.addProperty("signs_migrated", stats.signsMigrated());
        root.addProperty("block_entity_ids_migrated", stats.blockEntityIdsMigrated());
        JsonArray packs = new JsonArray();
        for (Map<String, Object> p : packSummaries) {
            JsonElement e = toJsonElement(p);
            if (e != null) {
                packs.add(e);
            }
        }
        root.add("packs", packs);
        root.add("encounters", toJson());
        return GSON.toJson(root);
    }

    /** Parses a previously written report back (for tests / tooling). */
    public static JsonObject parseReport(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }
}
