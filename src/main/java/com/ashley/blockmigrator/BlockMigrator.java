package com.ashley.blockmigrator;

import java.nio.file.Path;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import com.ashley.blockmigrator.command.BlockMigratorCommand;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * BlockMigrator — generic legacy-world block migration for NeoForge 1.21.1.
 *
 * <p>The mod rewrites obsolete block ids in serialized chunk palettes before Minecraft decodes
 * them (hook: HEAD of {@code ChunkSerializer.read}, see {@code ChunkSerializerMixin}). This class
 * only wires the lifecycle; all behavior lives in {@code com.ashley.blockmigrator.migration.*}
 * and {@link MigrationManager}.
 *
 * <h2>Lifecycle</h2>
 *
 * <ol>
 *   <li>mod construction — config registered, event handlers subscribed;
 *   <li>{@code ServerAboutToStartEvent} — the guaranteed pre-first-chunk-load point (fires in
 *       dedicated, integrated and game-test servers before {@code loadLevel()}): packs are
 *       re-scanned and re-compiled so the published set always reflects the current pack files
 *       and the current mod list;
 *   <li>chunk loading — the mixin forwards each chunk NBT to {@link MigrationManager};
 *   <li>{@code ServerStoppingEvent} — the JSON migration report is written.
 * </ol>
 */
// The value here should match an entry in the META-INF/neoforge.mods.toml file
@Mod(BlockMigrator.MODID)
public class BlockMigrator {
    // Define mod id in a common place for everything to reference
    public static final String MODID = "blockmigrator";
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public BlockMigrator(IEventBus modEventBus, ModContainer modContainer) {
        // Register our mod's ModConfigSpec so that FML can create and load the config file for us
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);

        // Register ourselves for server and other game events we are interested in.
        NeoForge.EVENT_BUS.register(this);

        // Initial compile as early as the mod bus allows; the authoritative recompile happens
        // at ServerAboutToStart (before the first chunk load) regardless.
        modEventBus.addListener(this::commonSetup);

        // (Re)compile when the common config is reloaded on a running server (/reload).
        modEventBus.addListener(this::onModConfig);
    }

    private void commonSetup(net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) {
        MigrationManager.INSTANCE.compileAtSetup();
    }

    // ------------------------------------------------------------------
    // game-bus events
    // ------------------------------------------------------------------

    /** Runs before other pre-start subscribers can read linked resources or reject our pending marker. */
    @net.neoforged.bus.api.SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public void onNpcBeforeLevelLoad(ServerAboutToStartEvent event) {
        try {
            com.ashley.blockmigrator.migration.compat.FlashNpcStartup.beforeLevelLoad(event.getServer());
        } catch (Exception ex) {
            throw new IllegalStateException("BlockMigrator FlashNPC startup migration failed BEFORE level load; no legacy NPCs were handed to Minecraft. Inspect world/blockmigrator-flashnpcs/journal.json and its verified backups",ex);
        }
    }

    /**
     * Fires before the world is loaded in every server type (dedicated, integrated, game-test) —
     * the guaranteed moment to publish the migration set before the first chunk deserialization.
     */
    @net.neoforged.bus.api.SubscribeEvent
    public void onServerAboutToStart(ServerAboutToStartEvent event) {
        try {
            com.ashley.blockmigrator.cleanup.CityCleanup.runPending(
                    event.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT))
                    .ifPresent(path -> LOGGER.info("[BlockMigrator] City cleanup completed; verified backup: {}", path));
        } catch (Exception ex) {
            // Fail closed: do not load chunks after an incomplete cleanup.
            throw new IllegalStateException("BlockMigrator city cleanup failed; inspect world/blockmigrator-cleanup before restarting", ex);
        }
        MigrationManager.INSTANCE.reload("server about to start");
        try {
            com.ashley.blockmigrator.migration.compat.NeonStartup.beforeLevelLoad(event.getServer());
        } catch(Exception ex) {
            throw new IllegalStateException("Neon lettering repair stopped BEFORE level load; inspect world/blockmigrator-neon-v1/journal.json and its verified backups",ex);
        }
        try {
            com.ashley.blockmigrator.migration.compat.GeometryStartup.beforeLevelLoad(event.getServer());
        } catch(Exception ex) {
            throw new IllegalStateException("Geometry repair stopped BEFORE level load; inspect world/blockmigrator-geometry-v1/journal.json and its verified backups",ex);
        }
        try {
            com.ashley.blockmigrator.migration.compat.CreateRailwayStartup.beforeLevelLoad(event.getServer());
        } catch(Exception ex) {
            throw new IllegalStateException("Create railway link repair stopped BEFORE level load; inspect world/blockmigrator-railway-links-v1 and its verified backups",ex);
        }
        try {
            com.ashley.blockmigrator.migration.compat.FantasyDoorStartup.beforeLevelLoad(event.getServer());
        } catch(Exception ex) {
            throw new IllegalStateException("Fantasy Furniture door repair stopped BEFORE level load; inspect world/blockmigrator-fantasy-doors-v1/journal.json and its verified backups",ex);
        }
        try {
            com.ashley.blockmigrator.migration.compat.FramedFenceGateStartup.beforeLevelLoad(event.getServer());
        } catch(Exception ex) {
            throw new IllegalStateException("Framed fence gate repair stopped BEFORE level load; inspect world/blockmigrator-framed-fence-gates-v1/journal.json and its verified backups",ex);
        }
        try {
            com.ashley.blockmigrator.migration.compat.CorpseStartup.beforeLevelLoad(event.getServer());
        } catch(Exception ex) {
            throw new IllegalStateException("First-launch corpse cleanup stopped BEFORE level load; inspect world/blockmigrator-corpse-cleanup-v1/journal.json and its verified backups",ex);
        }
    }

    @net.neoforged.bus.api.SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        if (Config.WRITE_REPORT_ON_STOP.get()) {
            writeReport("server stop");
        }
    }

    @net.neoforged.bus.api.SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        BlockMigratorCommand.register(event.getDispatcher());
    }

    // ------------------------------------------------------------------
    // mod-bus events
    // ------------------------------------------------------------------

    private void onModConfig(ModConfigEvent event) {
        if (!event.getConfig().getModId().equals(MODID)) {
            return;
        }
        // Only react to reloads on a running server: at initial load time the mod list is not
        // fully populated yet, so required_mods checks could be wrong. ServerAboutToStart is
        // the authoritative pre-chunk-load compile point and always runs before chunks load.
        if (event instanceof ModConfigEvent.Reloading) {
            MigrationManager.INSTANCE.reload("config reload");
        }
    }

    /** Writes the JSON migration report; used on stop and by /blockmigrator report. */
    public static void writeReport(String origin) {
        try {
            String json = MigrationManager.INSTANCE.renderReport();
            if (json.isEmpty() || json.equals("{}")) {
                LOGGER.info("[BlockMigrator] no migration set published; skipping report ({})", origin);
                return;
            }
            Path path = Path.of(Config.REPORT_PATH.get());
            if (!path.isAbsolute()) {
                path = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve(path);
            }
            java.nio.file.Files.createDirectories(path.toAbsolutePath().getParent());
            java.nio.file.Files.writeString(path, json);
            LOGGER.info("[BlockMigrator] migration report written to {} ({})", path, origin);
        } catch (Exception e) {
            LOGGER.error("[BlockMigrator] failed to write migration report ({})", origin, e);
        }
    }
}
