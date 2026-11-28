package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.BlockMigrator;
import com.ashley.blockmigrator.Config;
import com.google.gson.*;
import java.io.IOException;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/** The only runtime entry is the highest-priority pre-level-load event, while Minecraft owns session.lock. */
public final class FlashNpcStartup {
    private FlashNpcStartup() {}
    public record Result(String state, int converted, int recovered, int existing, int changedFiles, Path journal) {}

    public static void beforeLevelLoad(MinecraftServer server) throws IOException {
        FlashNpcBundle bundle = FlashNpcBundle.bundled();
        Result result = run(server.getWorldPath(LevelResource.ROOT), FMLPaths.GAMEDIR.get(), bundle,
                Config.ENABLED.get() && Config.FLASH_NPC_STARTUP_MIGRATION.get(), () -> prerequisites(bundle));
        if (!result.state().equals("UNRELATED_WORLD"))
            BlockMigrator.LOGGER.info("[BlockMigrator] FlashNPC startup {} BEFORE level load: converted={}, recovered={}, existing={}, changedFiles={}; journal={}",
                    result.state(), result.converted(), result.recovered(), result.existing(), result.changedFiles(), result.journal());
    }

    private static void prerequisites(FlashNpcBundle bundle) throws IOException {
        ModList mods = ModList.get();
        if (!mods.isLoaded("customnpcs") || !mods.isLoaded("crimeadditions") || !mods.isLoaded("ftbquests") || !mods.isLoaded("ftblibrary") || !mods.isLoaded("ftbteams"))
            throw new IOException("FlashNPC conversion requires CustomNPCs, CrimeAdditions with NPC support, and FTB Quests/Library/Teams; no world records were loaded");
        String version = mods.getModContainerById("customnpcs").orElseThrow().getModInfo().getVersion().toString();
        if (!version.equals(bundle.manifest.get("requiredCustomNpcsVersion").getAsString()))
            throw new IOException("CustomNPCs version differs from the verified NPC serialization: " + version);
        for (String id : List.of("customnpcs:customnpc", "customnpcs:customnpcalex"))
            if (!BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(id))) throw new IOException("NPC target factory not registered: " + id);
        for (CompoundTag npc : bundle.npcs.values()) validateItems(npc,"");
        if (FlashNpcStartup.class.getClassLoader().getResource("com/ashley/crimeadditions/compat/FlashNpcCompatibility.class") == null ||
                FlashNpcStartup.class.getClassLoader().getResource("crimeadditions.flashnpcs.mixins.json") == null)
            throw new IOException("Installed CrimeAdditions lacks permanent NPC compatibility; install the integrated build on server and clients");
    }

    @FunctionalInterface interface Prerequisites { void verify() throws IOException; }
    static Result run(Path worldPath, Path gamePath, FlashNpcBundle bundle, boolean enabled, Prerequisites prerequisites) throws IOException {
        return run(worldPath,gamePath,bundle,enabled,prerequisites,0);
    }
    /** Package-private interruption seam for transaction tests, never a runtime setting. */
    static Result run(Path worldPath, Path gamePath, FlashNpcBundle bundle, boolean enabled, Prerequisites prerequisites, int failAfter) throws IOException {
        FlashNpcTransaction transaction = new FlashNpcTransaction(worldPath, gamePath);
        Path world = transaction.world, game = transaction.game;
        if (bundle.manifest.has("protectedOriginalWorld") && world.equals(Path.of(bundle.manifest.get("protectedOriginalWorld").getAsString()).toAbsolutePath().normalize()))
            throw new IOException("Original 1.18.2 world is protected; start a working copy instead");
        Path pending = FlashNpcTransaction.safe(world, FlashNpcTransaction.PENDING);
        if (Files.exists(pending) && !Files.exists(transaction.journal)) throw new IOException("Foreign/interrupted offline NPC transaction; recover its journal before world load: " + pending);
        Map<Path,byte[]> observed = new LinkedHashMap<>();
        Map<Path,FlashNpcRegion> regions = scan(world, observed);
        Map<UUID,Located> seen = new HashMap<>(); List<Located> legacy = new ArrayList<>(); int knownNative = 0;
        for (FlashNpcRegion region : regions.values()) for (var chunk : region.chunks.entrySet()) {
            ListTag entities = chunk.getValue().getList("Entities",10);
            for (Tag tag : entities) collect((CompoundTag)tag, region, chunk.getKey(), seen, legacy);
        }
        for (var entry : seen.entrySet()) if (bundle.npcs.containsKey(entry.getKey()) && entry.getValue().entity.getString("id").startsWith("customnpcs:")) knownNative++;
        boolean identity = identity(world, bundle, observed);
        if (!Files.exists(transaction.journal) && legacy.isEmpty() && !identity)
            return new Result("UNRELATED_WORLD",0,0,knownNative,0,null);
        protectFromQueuedCleanup(world,bundle,seen);
        boolean rollingBack=Files.exists(transaction.journal) && transaction.readJournal().get("state").getAsString().equals("ROLLING_BACK");
        if (!enabled && !rollingBack) throw new IOException("FlashNPC startup migration is disabled; refusing to let Minecraft discard legacy NPCs or bypass a pending transaction");
        if (!rollingBack) prerequisites.verify();
        Files.createDirectories(transaction.control);
        Path lockPath = FlashNpcTransaction.safe(transaction.control, "startup.lock");
        try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            FileLock lock;
            try { lock = channel.tryLock(); } catch (OverlappingFileLockException ex) { throw new IOException("Another NPC migration is running",ex); }
            if (lock == null) throw new IOException("Another NPC migration is running");
            try (lock) {
                if (Files.exists(transaction.journal)) {
                    JsonObject journal = transaction.readJournal();
                    if (!journal.get("bundleId").getAsString().equals(bundle.id)) throw new IOException("NPC journal belongs to a different migration data version");
                    String state = journal.get("state").getAsString();
                    if (state.equals("ROLLING_BACK")) { transaction.process(true,0);throw new IOException("Interrupted NPC rollback completed before level load; resolve the restored world version before restarting"); }
                    if (state.equals("ROLLED_BACK")) throw new IOException("NPC conversion was rolled back. Preserve this recovery directory and resolve the world version before starting");
                    if (state.equals("PREPARED") || Files.exists(pending)) {
                        if(journal.has("worldIdentityVerified") && journal.get("worldIdentityVerified").getAsBoolean() && !identity)
                            throw new IOException("Archived city UID/seed changed during interrupted NPC conversion");
                        int changes = transaction.process(false, 0,() -> verifyCompletion(world,game,bundle));
                        return result("RESUMED",transaction.readJournal(),changes,transaction.journal);
                    }
                    if (!state.equals("COMMITTED")) throw new IOException("Unknown NPC migration state: " + state);
                    if (!legacy.isEmpty()) throw new IOException("Legacy NPCs appeared after a committed transaction; preserve backups and inspect before loading this world");
                    // Normal saves/deaths/editor changes are allowed: never reapply a completed transaction.
                    return new Result("ALREADY_COMMITTED",0,0,knownNative,0,transaction.journal);
                }
                for (Located location : legacy) {
                    if (!location.entity.hasUUID("UUID") || !bundle.npcs.containsKey(location.entity.getUUID("UUID")))
                        throw new IOException("Unrecognized FlashNPC; no data was discarded: " + location.region.path + "/" + location.slot);
                }
                long known = bundle.npcs.keySet().stream().filter(seen::containsKey).count();
                boolean recoverMissing = identity && (knownNative == 0 || !legacy.isEmpty());
                if (!identity && known != bundle.npcs.size()) throw new IOException("World identity does not match the archived city; refusing to restore missing NPCs into another world");
                Map<Path,byte[]> replacements = new LinkedHashMap<>(); Map<String,String> outcomes = new LinkedHashMap<>();
                for (var entry : bundle.npcs.entrySet()) {
                    UUID uuid = entry.getKey(); CompoundTag nativeTag = entry.getValue(); Located location = seen.get(uuid);
                    if (location != null) {
                        if (location.entity.getString("id").startsWith("customnpcs:")) {
                            CompoundTag marker = location.entity.getCompound("NeoForgeData").getCompound("crimeadditions:flashnpc");
                            CompoundTag expected = nativeTag.getCompound("NeoForgeData").getCompound("crimeadditions:flashnpc");
                            for (String key : List.of("version","source","dialogueReference","textColor","trades","graph","approvedItemOmissions","sourceFallbackSkin"))
                                if (!sameRecoveryField(key,marker.get(key),expected.get(key))) throw new IOException("Native UUID/immutable recovery collision: " + uuid + "/" + key);
                            outcomes.put(uuid.toString(),"already_native"); continue;
                        }
                        if (!location.entity.equals(FlashNpcBundle.source(nativeTag))) throw new IOException("FlashNPC differs from archived source; preserved without overwrite: " + uuid);
                        String archived = bundle.records.get(uuid).get("sourceFile").getAsString().substring(6);
                        if (!world.relativize(location.region.path).toString().replace('\\','/').equals(archived) || location.slot != bundle.records.get(uuid).get("slot").getAsInt())
                            throw new IOException("Source NPC dimension/region differs from archive: " + uuid);
                        replace(location.entity,nativeTag); location.region.changes.put(location.slot,location.region.chunks.get(location.slot));
                        outcomes.put(uuid.toString(),"converted");
                    } else if (recoverMissing) {
                        JsonObject row = bundle.records.get(uuid);
                        Path path = FlashNpcTransaction.safe(world,row.get("sourceFile").getAsString().substring(6));
                        FlashNpcRegion region = regions.get(path);
                        if (region == null) { observed.put(path,null); region = new FlashNpcRegion(path); regions.put(path,region); }
                        int slot = row.get("slot").getAsInt(); CompoundTag chunk = region.chunks.get(slot);
                        if (chunk == null) {
                            chunk = new CompoundTag(); chunk.putInt("DataVersion",3955); chunk.putIntArray("Position",new int[]{region.chunkX(slot),region.chunkZ(slot)});
                            chunk.put("Entities",new ListTag()); region.chunks.put(slot,chunk);
                        }
                        chunk.getList("Entities",10).add(nativeTag.copy()); region.changes.put(slot,chunk);
                        outcomes.put(uuid.toString(),"recovered_from_archive");
                    } else outcomes.put(uuid.toString(),"absent_in_already_native_world_preserved");
                }
                for (var region : regions.values()) for (var entry : region.replacements().entrySet()) {
                    if (!observed.containsKey(entry.getKey())) observed.put(entry.getKey(),Files.exists(entry.getKey()) ? FlashNpcTransaction.readSafe(entry.getKey()) : null);
                    replacements.put(entry.getKey(),entry.getValue());
                }
                nativeResources(world,bundle,replacements,observed);
                FlashNpcQuestMerge.plan(bundle,game,replacements,observed);
                transaction.prepare(bundle.id,replacements,observed,outcomes,identity);
                int changes = transaction.process(false,failAfter,() -> verifyCompletion(world,game,bundle));
                return result("COMMITTED",transaction.readJournal(),changes,transaction.journal);
            }
        }
    }

    private static Result result(String state,JsonObject journal,int changes,Path path) {
        var rows = journal.getAsJsonObject("npcs").asMap().values();
        return new Result(state,(int)rows.stream().filter(x->x.getAsString().equals("converted")).count(),
                (int)rows.stream().filter(x->x.getAsString().equals("recovered_from_archive")).count(),
                (int)rows.stream().filter(x->x.getAsString().equals("already_native")).count(),changes,path);
    }
    private static boolean sameRecoveryField(String key,Tag actual,Tag expected) {
        if(Objects.equals(actual,expected))return true;
        if(key.equals("approvedItemOmissions") && actual instanceof StringTag a && expected instanceof StringTag b)
            try{return JsonParser.parseString(a.getAsString()).equals(JsonParser.parseString(b.getAsString()));}catch(JsonParseException ignored){}
        return false;
    }
    private static void protectFromQueuedCleanup(Path world,FlashNpcBundle bundle,Map<UUID,Located> seen) throws IOException {
        Path request=FlashNpcTransaction.safe(world,"blockmigrator-cleanup/request.txt");
        if(!Files.exists(request))return;
        String state=new String(FlashNpcTransaction.readSafe(request),java.nio.charset.StandardCharsets.UTF_8);
        if(!state.equals("city-cleanup-v1\npending\n") && !state.equals("city-cleanup-v1\nrunning\n"))return;
        Set<Path> npcRegions=new HashSet<>();
        for(var row:bundle.records.values())npcRegions.add(FlashNpcTransaction.safe(world,row.get("sourceFile").getAsString().substring(6)));
        for(var entry:seen.entrySet())if(bundle.npcs.containsKey(entry.getKey()))npcRegions.add(entry.getValue().region.path);
        for(Path relative:com.ashley.blockmigrator.cleanup.CityCleanup.scan(world).files())
            if(npcRegions.contains(world.resolve(relative)))throw new IOException("Queued city cleanup would remove a saved NPC region; cancel or resolve the cleanup before NPC conversion: "+relative);
    }
    private static void verifyCompletion(Path world,Path game,FlashNpcBundle bundle) throws IOException {
        reconcile(world,bundle);
        Map<Path,byte[]> remaining=new LinkedHashMap<>(),observed=new LinkedHashMap<>();
        nativeResources(world,bundle,remaining,observed);
        FlashNpcQuestMerge.plan(bundle,game,remaining,observed);
        if(!remaining.isEmpty())throw new IOException("NPC linked resources were incomplete after the transaction; refusing level load");
    }
    private static void validateItems(Tag tag,String path) throws IOException {
        if (tag instanceof CompoundTag compound) {
            if (compound.contains("id",8) && (compound.contains("count") || compound.contains("components") || compound.contains("Slot")) &&
                    !compound.getString("id").isEmpty() && !BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(compound.getString("id"))))
                throw new IOException("NPC live item is unavailable in the installed target registry: " + compound.getString("id") + " at " + path);
            for(String key:compound.getAllKeys()) {
                if(path.equals("/NeoForgeData/crimeadditions:flashnpc") && (key.equals("source") || key.equals("graph")))continue;
                validateItems(compound.get(key),path+"/"+key);
            }
        } else if(tag instanceof ListTag list)for(int i=0;i<list.size();i++)validateItems(list.get(i),path+"/"+i);
    }
    private record Located(FlashNpcRegion region,int slot,CompoundTag entity) {}
    private static void collect(CompoundTag entity,FlashNpcRegion region,int slot,Map<UUID,Located> seen,List<Located> legacy) throws IOException {
        Located location = new Located(region,slot,entity);
        if (entity.hasUUID("UUID") && seen.putIfAbsent(entity.getUUID("UUID"),location) != null) throw new IOException("Duplicate entity UUID before NPC conversion: " + entity.getUUID("UUID"));
        if (entity.getString("id").equals("flashnpcs:npc")) legacy.add(location);
        for (Tag passenger : entity.getList("Passengers",10)) collect((CompoundTag)passenger,region,slot,seen,legacy);
    }
    private static void replace(CompoundTag target,CompoundTag value) {
        for (String key : new ArrayList<>(target.getAllKeys())) target.remove(key);
        for (String key : value.getAllKeys()) target.put(key,value.get(key).copy());
    }
    private static Map<Path,FlashNpcRegion> scan(Path world,Map<Path,byte[]> observed) throws IOException {
        Map<Path,FlashNpcRegion> regions = new LinkedHashMap<>();
        try (var paths = Files.walk(world)) {
            for (Path path : paths.sorted().toList()) {
                if (path.startsWith(world.resolve(FlashNpcTransaction.DIRECTORY))) continue;
                if (Files.isSymbolicLink(path)) throw new IOException("Redirected world path during NPC scan: " + path);
                if (!path.getFileName().toString().endsWith(".mca") || path.getParent() == null || !path.getParent().getFileName().toString().equals("entities")) continue;
                path = FlashNpcTransaction.safe(world,world.relativize(path).toString());
                FlashNpcRegion region = new FlashNpcRegion(path); regions.put(path,region); observed.put(path,region.original); observed.putAll(region.externalOriginals);
            }
        }
        return regions;
    }
    static boolean identity(Path world,FlashNpcBundle bundle,Map<Path,byte[]> observed) throws IOException {
        Path uid = FlashNpcTransaction.safe(world,"uid.dat"), level = FlashNpcTransaction.safe(world,"level.dat");
        if (!Files.exists(uid) || !Files.exists(level)) return false;
        // Minecraft legitimately rewrites level.dat metadata before this event on every boot.
        // Watch immutable uid.dat bytes; verify the seed semantically again when resuming.
        byte[] uidBytes = FlashNpcTransaction.readSafe(uid), levelBytes = FlashNpcTransaction.readSafe(level); observed.put(uid,uidBytes);
        if (!FlashNpcTransaction.hash(uidBytes).equals(bundle.manifest.get("worldUidSHA256").getAsString())) return false;
        CompoundTag data = NbtIo.readCompressed(new java.io.ByteArrayInputStream(levelBytes),NbtAccounter.create(64L*1024*1024)).getCompound("Data");
        return data.getCompound("WorldGenSettings").getLong("seed") == bundle.manifest.get("worldSeed").getAsLong();
    }
    private static void nativeResources(Path world,FlashNpcBundle bundle,Map<Path,byte[]> replacements,Map<Path,byte[]> observed) throws IOException {
        Map<Integer,Path> ids = new HashMap<>(); Path dialogs = FlashNpcTransaction.safe(world,"customnpcs/dialogs");
        if (Files.exists(dialogs)) try (var paths = Files.walk(dialogs)) {
            for (Path path : paths.sorted().toList()) {
                if (Files.isSymbolicLink(path)) throw new IOException("Redirected native dialogue path");
                if (!path.toString().endsWith(".json")) continue;
                path = FlashNpcTransaction.safe(world,world.relativize(path).toString());
                observed.put(path,FlashNpcTransaction.readSafe(path));
                int id;
                try { id = Integer.parseInt(path.getFileName().toString().replace(".json","")); }
                catch (NumberFormatException ex) { throw new IOException("Invalid existing dialogue filename: " + path,ex); }
                if (ids.putIfAbsent(id,path) != null) throw new IOException("Duplicate native dialogue ID: " + id);
            }
        }
        for (var entry : bundle.files.entrySet()) {
            String name = entry.getKey(); if (!name.startsWith("dialogs/") && !name.startsWith("clones/")) continue;
            Path target = FlashNpcTransaction.safe(world,"customnpcs/" + name);
            if (name.startsWith("dialogs/")) {
                int id = Integer.parseInt(target.getFileName().toString().replace(".json",""));
                if (ids.containsKey(id) && !ids.get(id).equals(target)) throw new IOException("Native dialogue ID collision: " + id);
            }
            byte[] existing = Files.exists(target,LinkOption.NOFOLLOW_LINKS) ? FlashNpcTransaction.readSafe(target) : null; observed.put(target,existing);
            if (existing != null && !Arrays.equals(existing,entry.getValue())) throw new IOException("Existing native record differs; preserved without overwrite: " + target);
            if (existing == null) replacements.put(target,entry.getValue());
        }
    }
    private static void reconcile(Path world,FlashNpcBundle bundle) throws IOException {
        Map<Path,byte[]> observed = new HashMap<>(); Map<UUID,Located> seen = new HashMap<>(); List<Located> legacy = new ArrayList<>();
        for (FlashNpcRegion region : scan(world,observed).values()) for (var chunk : region.chunks.entrySet())
            for (Tag tag : chunk.getValue().getList("Entities",10)) collect((CompoundTag)tag,region,chunk.getKey(),seen,legacy);
        if (!legacy.isEmpty()) throw new IOException("Legacy NPC remained after startup conversion; refusing level load");
        JsonObject journal = new FlashNpcTransaction(world,world.getParent()).readJournal();
        for (var row : journal.getAsJsonObject("npcs").entrySet()) {
            if (row.getValue().getAsString().startsWith("absent_")) continue;
            UUID uuid = UUID.fromString(row.getKey()); Located located = seen.get(uuid);
            if (located == null || !located.entity.getString("id").equals(bundle.npcs.get(uuid).getString("id")) ||
                    !FlashNpcBundle.source(located.entity).equals(FlashNpcBundle.source(bundle.npcs.get(uuid))))
                throw new IOException("NPC UUID/source reconciliation failed before level load: " + uuid);
        }
    }
}
