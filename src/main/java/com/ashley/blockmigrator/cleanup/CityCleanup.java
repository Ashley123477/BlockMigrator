package com.ashley.blockmigrator.cleanup;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Pattern;

/** One-shot, pre-level-load cleanup of the main overworld only. No NBT rewriting. */
public final class CityCleanup {
    public static final String BOUNDS = "X/Z -1024 through 1023 (regions -2 through 1)";
    private static final String PREVIEW = "city-cleanup-v1\npreview\n";
    private static final String PENDING = "city-cleanup-v1\npending\n";
    private static final String RUNNING = "city-cleanup-v1\nrunning\n";
    private static final Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final Pattern EXTERNAL = Pattern.compile("c\\.(-?\\d+)\\.(-?\\d+)\\.mcc");
    private CityCleanup() {}

    public record Plan(List<Path> files, long bytes) {
        public Plan { files = List.copyOf(files); }
    }

    public static boolean outsideRegion(int x, int z) {
        return x < -2 || x > 1 || z < -2 || z > 1;
    }

    private static Path root(Path world) throws IOException {
        Path root = world.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(root) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("World root must be a real directory: " + root);
        // Reject symlinked ancestors too: cleanup must never follow redirected paths.
        for (Path p = root; p != null; p = p.getParent())
            if (Files.isSymbolicLink(p)) throw new IOException("Symlinked world path: " + p);
        if (!root.toRealPath().equals(root)) throw new IOException("Redirected world path: " + root);
        return root;
    }

    /** Metadata-only preview. Region-aligned bounds mean every candidate is wholly outside. */
    public static Plan scan(Path world) throws IOException {
        Path root = root(world);
        List<Path> files = new ArrayList<>();
        long bytes = 0;
        for (String name : List.of("region", "entities", "poi")) {
            Path directory = root.resolve(name);
            if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) continue;
            if (Files.isSymbolicLink(directory) || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Unsafe region directory: " + directory);
            if (!directory.toRealPath().equals(directory)) throw new IOException("Redirected region directory: " + directory);
            try (var entries = Files.newDirectoryStream(directory)) {
                for (Path file : entries) {
                    String filename = file.getFileName().toString();
                    if (!filename.endsWith(".mca") && !filename.endsWith(".mcc")) continue;
                    if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("Unsafe region file: " + file);
                    var region = REGION.matcher(filename);
                    var external = EXTERNAL.matcher(filename);
                    boolean outside;
                    try {
                        if (region.matches()) {
                            outside = outsideRegion(Integer.parseInt(region.group(1)), Integer.parseInt(region.group(2)));
                        } else if (external.matches()) {
                            outside = outsideRegion(Math.floorDiv(Integer.parseInt(external.group(1)), 32),
                                    Math.floorDiv(Integer.parseInt(external.group(2)), 32));
                        } else throw new IOException("Unrecognized region filename: " + file);
                    } catch (NumberFormatException ex) {
                        throw new IOException("Invalid region coordinate: " + file, ex);
                    }
                    if (outside) {
                        files.add(root.relativize(file));
                        bytes = Math.addExact(bytes, Files.size(file));
                    }
                }
            }
        }
        files.sort(Comparator.comparing(Path::toString));
        return new Plan(files, bytes);
    }

    private static Path control(Path world) throws IOException {
        Path dir = root(world).resolve("blockmigrator-cleanup");
        if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS)
                && (Files.isSymbolicLink(dir) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)))
            throw new IOException("Unsafe cleanup directory: " + dir);
        Files.createDirectories(dir);
        if (!dir.toRealPath().equals(dir)) throw new IOException("Redirected cleanup directory: " + dir);
        return dir;
    }

    private static String state(Path request) throws IOException {
        if (!Files.exists(request, LinkOption.NOFOLLOW_LINKS)) return "";
        if (Files.isSymbolicLink(request) || !Files.isRegularFile(request, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Unsafe cleanup request: " + request);
        String text = Files.readString(request);
        if (!Set.of(PREVIEW, PENDING, RUNNING).contains(text))
            throw new IOException("Invalid cleanup request; inspect " + request);
        return text;
    }

    public static Plan preview(Path world) throws IOException {
        Path dir = control(world);
        Path request = dir.resolve("request.txt");
        String current = state(request);
        if (!current.isEmpty() && !current.equals(PREVIEW))
            throw new IOException("Cleanup already queued or interrupted; inspect " + request);
        Plan plan = scan(world);
        if (Files.isSymbolicLink(dir.resolve("preview.txt")))
            throw new IOException("Unsafe preview file: " + dir.resolve("preview.txt"));
        Files.writeString(request, PREVIEW);
        Files.writeString(dir.resolve("preview.txt"), "Main overworld only: " + BOUNDS + "\n"
                + "Files: " + plan.files().size() + "; bytes: " + plan.bytes() + "\n"
                + "Final candidates are rescanned after shutdown, before next level load.\n"
                + String.join("\n", plan.files().stream().map(Path::toString).toList()) + "\n");
        return plan;
    }

    public static void queue(Path world) throws IOException {
        Path request = control(world).resolve("request.txt");
        if (!state(request).equals(PREVIEW)) throw new IOException("Run cleanup preview first.");
        Files.writeString(request, PENDING);
    }

    public static void cancel(Path world) throws IOException {
        Path request = control(world).resolve("request.txt");
        if (state(request).equals(RUNNING))
            throw new IOException("Interrupted cleanup requires manual recovery from its backup; inspect " + request);
        Files.deleteIfExists(request);
    }

    /** Called only during ServerAboutToStartEvent, never while level storage is active. */
    public static Optional<Path> runPending(Path world) throws IOException {
        // Nothing queued: return before the strict path checks, which would otherwise block every
        // server start on a symlinked/redirected world path even when no cleanup was requested.
        if (!Files.exists(world.toAbsolutePath().normalize().resolve("blockmigrator-cleanup"), LinkOption.NOFOLLOW_LINKS))
            return Optional.empty();
        Path root = root(world);
        Path dir = control(root);
        Path request = dir.resolve("request.txt");
        String current = state(request);
        if (current.isEmpty() || current.equals(PREVIEW)) return Optional.empty();
        if (current.equals(RUNNING))
            throw new IOException("Previous cleanup was interrupted. Restore files from the backup if needed, then remove " + request);
        Plan plan = scan(root);
        Path backup = Files.createDirectory(dir.resolve("backup-" + UUID.randomUUID()));
        Files.writeString(request, RUNNING);
        Map<Path, String> hashes = new LinkedHashMap<>();
        // Finish AND verify every backup before the first deletion. Failure leaves request
        // in RUNNING state so a subsequent startup cannot silently retry partial work.
        for (Path relative : plan.files()) {
            Path source = root.resolve(relative);
            Path target = backup.resolve(relative);
            Files.createDirectories(target.getParent());
            String hash = hash(source);
            Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
            if (!hash.equals(hash(target)) || !hash.equals(hash(source)))
                throw new IOException("Backup verification failed: " + source);
            hashes.put(relative, hash);
        }
        StringBuilder manifest = new StringBuilder("Main overworld only: " + BOUNDS + "\nSHA-256\tFile\n");
        hashes.forEach((file, hash) -> manifest.append(hash).append('\t').append(file).append('\n'));
        Files.writeString(backup.resolve("manifest.tsv"), manifest);
        Files.writeString(backup.resolve("RESTORE.txt"), "Stop Minecraft/server completely. Copy the region, entities and poi files\n"
                + "from this backup into their matching folders in the world root. Restoring overwrites\n"
                + "any new chunks saved in those same outside regions. Keep another copy first.\n"
                + "For interrupted cleanup, restore all backed-up files before removing request.txt.\n");
        for (var entry : hashes.entrySet()) {
            if (!entry.getValue().equals(hash(root.resolve(entry.getKey()))))
                throw new IOException("World changed during cleanup: " + entry.getKey());
        }
        for (Path relative : hashes.keySet()) Files.delete(root.resolve(relative));
        Files.writeString(backup.resolve("COMPLETED.txt"), "Removed " + hashes.size() + " outside files; verified backups retained.\n");
        Files.delete(request);
        return Optional.of(backup);
    }

    private static String hash(Path file) throws IOException {
        if (Files.isSymbolicLink(file)) throw new IOException("Symlinked file: " + file);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buffer = new byte[65536];
                int count;
                while ((count = in.read(buffer)) != -1) digest.update(buffer, 0, count);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
}
