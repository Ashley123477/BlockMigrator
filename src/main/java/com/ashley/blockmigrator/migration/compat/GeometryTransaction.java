package com.ashley.blockmigrator.migration.compat;

import com.google.gson.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** All backups/stages are durable and verified before PREPARED; startup resumes before level load. */
public final class GeometryTransaction {
    static final Gson JSON = new GsonBuilder().serializeNulls().setPrettyPrinting().create();
    public static final String DIRECTORY = "blockmigrator-geometry-v1";
    public static final String PENDING = ".geometry-migration-pending";
    final Path world, game, control, journal;
    final String pending, scope;
    private final String regionDirectory;

    GeometryTransaction(Path world, Path game) throws IOException {
        this(world,game,DIRECTORY,PENDING,"Original catwalk/prism positions only; other blocks and every block entity retained");
    }
    GeometryTransaction(Path world,Path game,String directory,String pending,String scope)throws IOException {
        this(world,game,directory,pending,scope,"region");
    }
    GeometryTransaction(Path world,Path game,String directory,String pending,String scope,String regionDirectory)throws IOException {
        if(!Set.of("region","entities").contains(regionDirectory))throw new IOException("Unexpected region storage directory");
        this.world = root(world); this.game = root(game);
        this.pending=pending;this.scope=scope;
        this.regionDirectory=regionDirectory;
        control = safe(this.world, directory); journal = control.resolve("journal.json");
    }

    static Path root(Path path) throws IOException {
        Path root = path.toAbsolutePath().normalize();
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) || !root.toRealPath().equals(root))
            throw new IOException("World/game root must be a real directory: " + root);
        for (Path p = root; p != null; p = p.getParent())
            if (Files.isSymbolicLink(p)) throw new IOException("Redirected migration root: " + p);
        return root;
    }

    static Path safe(Path root, String relative) throws IOException {
        Path path = root.resolve(relative).normalize();
        if (!path.startsWith(root) || path.equals(root) || Path.of(relative).isAbsolute())
            throw new IOException("Migration path escapes its root: " + relative);
        for (Path p = path; p != null && p.startsWith(root); p = p.getParent()) {
            if (Files.isSymbolicLink(p)) throw new IOException("Redirected migration path: " + p);
            if (Files.exists(p, LinkOption.NOFOLLOW_LINKS) && !p.toRealPath().equals(p))
                throw new IOException("Redirected migration path: " + p);
        }
        return path;
    }

    static byte[] readSafe(Path path) throws IOException {
        Path parent = root(path.toAbsolutePath().normalize().getParent());
        path = safe(parent, path.getFileName().toString());
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Expected regular migration file: " + path);
        return Files.readAllBytes(path);
    }

    static String hash(byte[] data) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    static String hash(Path path) throws IOException { return Files.exists(path, LinkOption.NOFOLLOW_LINKS) ? hash(readSafe(path)) : null; }

    static void atomic(Path path, byte[] bytes) throws IOException {
        safe(path.toAbsolutePath().normalize().getParent(), path.getFileName().toString());
        Files.createDirectories(path.getParent());
        Path temporary = path.resolveSibling(path.getFileName() + ".geometry-tmp");
        safe(path.getParent(), temporary.getFileName().toString());
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes); while (buffer.hasRemaining()) channel.write(buffer); channel.force(true);
        }
        Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    JsonObject readJournal() throws IOException { return JsonParser.parseString(new String(readSafe(journal), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject(); }
    void writeJournal(JsonObject data) throws IOException { atomic(journal, JSON.toJson(data).getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    static String nullable(JsonObject data, String key) { return !data.has(key) || data.get(key).isJsonNull() ? null : data.get(key).getAsString(); }

    Path target(JsonObject operation) throws IOException {
        String scope=operation.get("scope").getAsString(), path=operation.get("path").getAsString();
        Path parent=Path.of(path).getParent();
        if(!scope.equals("world")||parent==null||!parent.getFileName().toString().equals(regionDirectory)||!(path.endsWith(".mca")||path.endsWith(".mcc")))throw new IOException("Unexpected geometry transaction target: "+path);
        return safe(world,path);
    }

    void prepare(String bundleId, Map<Path, byte[]> replacements, Map<Path, byte[]> observed, Map<String,String> outcomes, boolean worldIdentityVerified) throws IOException {
        if (Files.exists(journal)) throw new IOException("Migration journal already exists: " + journal);
        Files.createDirectories(control);
        JsonArray operations = new JsonArray(); int index = 0;
        for (var replacement : replacements.entrySet()) {
            Path target = replacement.getKey();
            String before = hash(target), after = hash(replacement.getValue());
            if (Objects.equals(before, after)) continue;
            if (!observed.containsKey(target) || !Objects.equals(before, observed.get(target) == null ? null : hash(observed.get(target))))
                throw new IOException("File changed during preflight: " + target);
            String backup = "before/" + index + ".bin", stage = "after/" + index++ + ".bin";
            if (before != null) { atomic(safe(control, backup), observed.get(target)); if (!before.equals(hash(safe(control, backup)))) throw new IOException("Backup verification failed"); }
            atomic(safe(control, stage), replacement.getValue());
            if (!after.equals(hash(safe(control, stage)))) throw new IOException("Stage verification failed");
            JsonObject operation = new JsonObject();
            boolean worldFile = target.startsWith(world);
            operation.addProperty("scope", worldFile ? "world" : "game");
            operation.addProperty("path", (worldFile ? world : game).relativize(target).toString().replace('\\', '/'));
            operation.addProperty("before", before); operation.addProperty("after", after);
            operation.addProperty("backup", backup); operation.addProperty("stage", stage); target(operation);
            operations.add(operation);
        }
        // Also verify read-only neighbours and every file used for collision/UUID decisions.
        for (var entry : observed.entrySet())
            if (!Objects.equals(hash(entry.getKey()), entry.getValue() == null ? null : hash(entry.getValue())))
                throw new IOException("World/resource changed during preflight: " + entry.getKey());
        Set<Path> written = replacements.keySet(); JsonArray watched = new JsonArray();
        for (var entry : observed.entrySet()) if (!written.contains(entry.getKey())) {
            JsonObject row = new JsonObject(); boolean worldFile = entry.getKey().startsWith(world);
            row.addProperty("scope",worldFile ? "world" : "game");
            row.addProperty("path",(worldFile ? world : game).relativize(entry.getKey()).toString().replace('\\','/'));
            row.addProperty("hash",entry.getValue() == null ? null : hash(entry.getValue())); watched.add(row);
        }
        JsonObject data = new JsonObject(); data.addProperty("format", 1); data.addProperty("bundleId", bundleId); data.add("watched",watched);
        data.addProperty("worldIdentityVerified",worldIdentityVerified);
        data.addProperty("state", "PREPARED"); data.add("operations", operations); data.add("blocks", JSON.toJsonTree(outcomes));
        data.addProperty("worldRootAtPreparation", world.toString()); data.addProperty("gameRootAtPreparation", game.toString());
        data.addProperty("scope", scope);data.addProperty("pendingMarker",pending);
        writeJournal(data);
    }

    /** Validate ALL target and recovery hashes before the first mutation, then resume atomically. */
    public int process(boolean rollback, int failAfter) throws IOException {
        return process(rollback,failAfter,() -> {});
    }
    @FunctionalInterface interface Validation { void verify() throws IOException; }
    int process(boolean rollback, int failAfter, Validation validation) throws IOException {
        JsonObject data = readJournal();
        if (data.get("format").getAsInt() != 1) throw new IOException("Unsupported geometry transaction format");
        List<JsonObject> operations = new ArrayList<>(); data.getAsJsonArray("operations").forEach(t -> operations.add(t.getAsJsonObject()));
        if (rollback) Collections.reverse(operations);
        List<JsonObject> changes = new ArrayList<>();
        if (data.has("watched")) for (var element : data.getAsJsonArray("watched")) {
            JsonObject row = element.getAsJsonObject(); Path root = row.get("scope").getAsString().equals("world") ? world : game;
            Path path = safe(root,row.get("path").getAsString());
            if (!Objects.equals(hash(path),nullable(row,"hash"))) throw new IOException("Read-only collision/input record changed during interrupted geometry transaction: " + path);
        }
        for (var operation : operations) {
            if (!operation.has("before") || !operation.has("after") || operation.get("after").isJsonNull()) throw new IOException("Incomplete geometry transaction hash metadata");
            Path target = target(operation);
            String wanted = nullable(operation, rollback ? "before" : "after"), other = nullable(operation, rollback ? "after" : "before");
            String current = hash(target);
            if (!Objects.equals(current, wanted) && !Objects.equals(current, other))
                throw new IOException("File changed after geometry transaction; restore an independent backup: " + target);
            // Both sides must remain recoverable even if this operation is already applied.
            for (String side : List.of("before", "after")) {
                String expected = nullable(operation, side);
                if (expected != null && !expected.equals(hash(safe(control, operation.get(side.equals("before") ? "backup" : "stage").getAsString()))))
                    throw new IOException("Corrupt geometry recovery data: " + target + "/" + side);
            }
            if (!Objects.equals(current, wanted)) changes.add(operation);
        }
        Path marker = safe(world, pending);
        if (Files.exists(marker) && !new String(readSafe(marker), java.nio.charset.StandardCharsets.UTF_8).equals(markerText(data)))
            throw new IOException("A different geometry transaction owns the pending marker");
        if (rollback) { data.addProperty("state","ROLLING_BACK"); writeJournal(data); }
        atomic(marker, markerText(data).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        int changed = 0;
        for (var operation : changes) {
            Path target = target(operation); String desired = nullable(operation, rollback ? "before" : "after");
            if (desired == null) Files.deleteIfExists(target);
            else atomic(target, readSafe(safe(control, operation.get(rollback ? "backup" : "stage").getAsString())));
            changed++;
            if (failAfter > 0 && changed == failAfter) throw new IOException("Injected geometry transaction interruption");
        }
        for (var operation : operations)
            if (!Objects.equals(hash(target(operation)),nullable(operation,rollback ? "before" : "after"))) throw new IOException("geometry transaction write verification failed: " + target(operation));
        validation.verify();
        data.addProperty("state", rollback ? "ROLLED_BACK" : "COMMITTED"); writeJournal(data); Files.deleteIfExists(marker);
        return changed;
    }

    static String markerText(JsonObject data) { String marker=data.has("pendingMarker")?data.get("pendingMarker").getAsString():PENDING;return (marker.equals(PENDING)?"blockmigrator-geometry-v1-v1":marker)+"\n" + data.get("bundleId").getAsString() + "\n"; }
}
