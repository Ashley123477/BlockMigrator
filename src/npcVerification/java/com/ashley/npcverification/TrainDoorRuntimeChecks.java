package com.ashley.npcverification;

import com.google.gson.*;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.decoration.slidingDoor.*;
import com.simibubi.create.content.trains.entity.*;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.station.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.core.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/** Invokes the installed Create 6.0.10 door behaviour on every saved door, with actual station BEs. */
public final class TrainDoorRuntimeChecks {
    static void check(boolean ok,String text){if(!ok)throw new IllegalStateException(text);}
    static class NativeProbe extends SlidingDoorMovementBehaviour {
        Direction facing(MovementContext c){return getDoorFacing(c);}
        boolean wanted(MovementContext c){return shouldOpen(c);}
    }
    public static void run(MinecraftServer server)throws Exception {
        Path world=server.getWorldPath(LevelResource.ROOT),out=Path.of(System.getProperty("npc.root")).resolve("outputs/train-doors-20261009");
        boolean migratorLoaded=net.neoforged.fml.ModList.get().isLoaded("blockmigrator");
        if(System.getProperty("npc.phase").contains("without"))check(!migratorLoaded,"Removal verification still has BlockMigrator loaded");
        var journal=JsonParser.parseString(Files.readString(world.resolve("blockmigrator-railway-links-v1/journal.json"))).getAsJsonObject();check(journal.get("state").getAsString().equals("COMMITTED"),"Startup railway journal not committed");
        check(Create.RAILWAYS.trains.size()==2,"Two trains missing from native railway manager");
        var fixture=NbtIo.readCompressed(world.resolve("blockmigrator-railway-links-v1/after.dat"),NbtAccounter.unlimitedHeap()).getCompound("data");
        var stations=new ArrayList<GlobalStation>();int totalStations=0;
        for(var graph:Create.RAILWAYS.trackNetworks.values())for(var s:graph.getPoints(EdgePointType.STATION)) {
            totalStations++;check(!s.getBlockEntityPos().equals(BlockPos.ZERO),"Station link still origin: "+s.name);
            if(!s.getBlockEntityDimension().equals(net.minecraft.world.level.Level.OVERWORLD))continue;
            var pos=s.getBlockEntityPos();server.overworld().getChunk(pos);
            check(server.overworld().getBlockEntity(pos) instanceof StationBlockEntity,"Missing real station block: "+s.name+" at "+pos);
            var be=(StationBlockEntity)server.overworld().getBlockEntity(pos);check(be.doorControls!=null,"Missing native door controls");stations.add(s);
        }
        check(totalStations==13&&stations.size()==8,"Station census differs from source");
        int carriages=0,doors=0,modeChecks=0,brokenLinksReproduced=0,departureChecks=0,disabledChecks=0;
        var probe=new NativeProbe();var rows=new ArrayList<Map<String,Object>>();
        for(Tag raw:fixture.getList("Trains",10)) {
            var trainTag=(CompoundTag)raw;var train=Create.RAILWAYS.trains.get(trainTag.getUUID("Id"));check(train!=null,"Train UUID changed");
            var oldStation=train.currentStation;
            try {
                var station=stations.stream().filter(s->train.graph.getPoint(EdgePointType.STATION,s.id)!=null).findFirst().orElseThrow();
                var be=(StationBlockEntity)server.overworld().getBlockEntity(station.getBlockEntityPos());var originalMode=be.doorControls.mode;
                try {
                    var saved=trainTag.getList("Carriages",10);
                    for(int index=0;index<saved.size();index++) {
                        var entity=EntityType.loadEntityRecursive(saved.getCompound(index).getCompound("Entity").copy(),server.overworld(),e->e);
                        check(entity instanceof CarriageContraptionEntity,"Saved carriage did not deserialize natively");var cce=(CarriageContraptionEntity)entity;
                        // Carriage.setBlock broadcasts to its present dimensional entities. Give this fixture
                        // its own native carriage and present-entity registry, sharing only station lookup.
                        var fixtureCarriage=Carriage.read(saved.getCompound(index).copy(),server.registryAccess(),train.graph,com.simibubi.create.content.trains.graph.DimensionPalette.read(fixture));
                        fixtureCarriage.train=train;fixtureCarriage.getDimensional(server.overworld()).entity=new java.lang.ref.WeakReference<>(cce);
                        var field=CarriageContraptionEntity.class.getDeclaredField("carriage");field.setAccessible(true);field.set(cce,fixtureCarriage);
                        var contraption=cce.getContraption();check(contraption!=null,"Missing captured structure");carriages++;
                        for(var actor:contraption.getActors()) {
                            var context=actor.getRight();if(!(context.state.getBlock() instanceof SlidingDoorBlock)||context.state.getValue(DoorBlock.HALF)!=DoubleBlockHalf.LOWER)continue;
                            doors++;context.position=cce.toGlobalVector(Vec3.atCenterOf(context.localPos),1);context.rotation=v->cce.applyRotation(v,1);context.motion=Vec3.ZERO;context.firstMovement=false;context.disabled=false;train.currentStation=station.id;
                            var stationPos=station.blockEntityPos;be.doorControls.mode=DoorControl.ALL;context.temporaryData=null;
                            station.blockEntityPos=BlockPos.ZERO;
                            try {check(!probe.wanted(context),"Broken link unexpectedly works");brokenLinksReproduced++;}finally{station.blockEntityPos=stationPos;}
                            for(var mode:DoorControl.values()) {
                                be.doorControls.mode=mode;context.temporaryData=null;context.data.remove("Open");
                                boolean expected=mode==DoorControl.ALL||(mode!=DoorControl.NONE&&mode.matches(probe.facing(context)));
                                check(probe.wanted(context)==expected,"Native station direction predicate differs");probe.tick(context);
                                check(contraption.getBlocks().get(context.localPos).state().getValue(DoorBlock.OPEN)==expected,"Door failed actual native tick: "+mode+" train="+train.name.getString()+" carriage="+index+" pos="+context.localPos+" actor="+context.state+" block="+contraption.getBlocks().get(context.localPos).state()+" data="+context.data+" BE="+context.blockEntityData+" first="+context.firstMovement+" client="+context.world.isClientSide()+" sameContraption="+(context.contraption==contraption));
                                check(contraption.getBlocks().get(context.localPos.above()).state().getValue(DoorBlock.OPEN)==expected,"Upper door half desynchronized");modeChecks++;
                            }
                            be.doorControls.mode=DoorControl.ALL;context.data.remove("Open");context.temporaryData=null;probe.tick(context);check(contraption.getBlocks().get(context.localPos).state().getValue(DoorBlock.OPEN),"Door did not open at arrival");
                            context.motion=new Vec3(.2,0,0);probe.tick(context);check(!contraption.getBlocks().get(context.localPos).state().getValue(DoorBlock.OPEN),"Moving train door stayed open");departureChecks++;
                            context.motion=Vec3.ZERO;probe.tick(context);context.disabled=true;probe.tick(context);check(!contraption.getBlocks().get(context.localPos).state().getValue(DoorBlock.OPEN),"Disabled door opened");disabledChecks++;context.disabled=false;
                            train.currentStation=null;context.temporaryData=null;check(!probe.wanted(context),"Door opens away from station");train.currentStation=station.id;
                        }
                    }
                    rows.add(Map.of("train",train.name.getString(),"originalStationMode",originalMode.name()));
                } finally {be.doorControls.mode=originalMode;}
            } finally {train.currentStation=oldStation;}
        }
        check(carriages==14&&doors==30&&modeChecks==180,"Incomplete saved-door coverage");
        var report=new LinkedHashMap<String,Object>();report.putAll(Map.of("passed",true,"createVersion","6.0.10","nativeTrains",2,"nativeCarriages",carriages,"nativeStations",totalStations,"actualOverworldStationBlocks",stations.size(),"savedDoors",doors,"stationModeTicks",modeChecks,"brokenLinksReproduced",brokenLinksReproduced));
        report.put("departureClosures",departureChecks);report.put("disabledDoorChecks",disabledChecks);report.put("stationModesPreserved",rows);report.put("phase",System.getProperty("npc.phase"));
        report.put("blockMigratorLoaded",migratorLoaded);report.put("nativeCarriageRotations",true);
        Files.writeString(out.resolve("runtime-"+System.getProperty("npc.phase")+".json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));System.out.println("TRAIN_DOORS_PASS "+doors+" doors / "+modeChecks+" station mode checks");
    }
}
