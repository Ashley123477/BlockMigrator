package com.ashley.blockmigrator.migration.compat;

import com.ashley.blockmigrator.TestSupport;
import com.ashley.blockmigrator.migration.compile.*;
import com.ashley.blockmigrator.migration.pack.MigrationPackSchema;
import com.ashley.blockmigrator.migration.palette.PaletteRepacker;
import com.ashley.blockmigrator.migration.state.BlockStateTag;
import com.google.gson.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FramedFenceGateRepairTest {
    static JsonArray rows, audit;
    @TempDir Path temporary;
    @BeforeAll static void boot()throws Exception {
        TestSupport.ensureBootstrapped();
        rows=JsonParser.parseString(Files.readString(Path.of("src/main/resources/compat/framed-fence-gates-v1.json"))).getAsJsonObject().getAsJsonArray("blocks");
        audit=JsonParser.parseString(Files.readString(Path.of("reports/framed-fence-gates-20261012/audit.json"))).getAsJsonObject().getAsJsonArray("blocks");
    }
    static CompoundTag state(JsonObject json){var n=new CompoundTag();n.putString("Name",json.get("Name").getAsString());if(json.has("Properties")){var p=new CompoundTag();json.getAsJsonObject("Properties").entrySet().forEach(e->p.putString(e.getKey(),e.getValue().getAsString()));n.put("Properties",p);}return n;}
    static int index(JsonObject r){var p=r.getAsJsonArray("position");return Math.floorMod(p.get(1).getAsInt(),16)*256+Math.floorMod(p.get(2).getAsInt(),16)*16+Math.floorMod(p.get(0).getAsInt(),16);}
    static CompoundTag current(JsonObject row){return state(audit.asList().stream().map(JsonElement::getAsJsonObject).filter(r->r.get("position").equals(row.get("position"))&&r.get("region").equals(row.get("region"))).findFirst().orElseThrow().getAsJsonObject("current"));}
    static CompoundTag chunk(JsonObject row,int size) {
        var c=new CompoundTag();var section=new CompoundTag();section.putByte("Y",(byte)Math.floorDiv(row.getAsJsonArray("position").get(1).getAsInt(),16));
        var bs=new CompoundTag();var palette=new ListTag();palette.add(current(row));
        for(int i=1;i<size;i++){var s=new CompoundTag();s.putString("Name","minecraft:sentinel_"+i);palette.add(s);}bs.put("palette",palette);
        if(size>1){int[] cells=new int[4096];Arrays.fill(cells,size-1);cells[index(row)]=0;bs.putLongArray("data",PaletteRepacker.pack(cells,Math.max(4,PaletteRepacker.ceilLog2(size))));}
        section.put("block_states",bs);var sections=new ListTag();sections.add(section);c.put("sections",sections);
        var entities=new ListTag();var entity=new CompoundTag();entity.putString("id","framedblocks:framed_tile");var p=row.getAsJsonArray("position");for(int i=0;i<3;i++)entity.putInt(List.of("x","y","z").get(i),p.get(i).getAsInt());
        var camo=new CompoundTag();camo.putString("type","framedblocks:block");camo.put("state",state(row.getAsJsonObject("expectedCamoState")));entity.put("camo",camo);entity.putString("sentinel","all flags/data retained");entities.add(entity);c.put("block_entities",entities);return c;
    }
    static CompoundTag block(CompoundTag chunk,int x,int y,int z) {
        for(var raw:chunk.getList("sections",10)){var s=(CompoundTag)raw;if(s.getInt("Y")!=Math.floorDiv(y,16))continue;var bs=s.getCompound("block_states");var palette=bs.getList("palette",10);if(palette.isEmpty())return new CompoundTag();int i=Math.floorMod(y,16)*256+Math.floorMod(z,16)*16+Math.floorMod(x,16);return palette.getCompound(palette.size()==1?0:PaletteRepacker.unpack(bs.getLongArray("data"),Math.max(4,PaletteRepacker.ceilLog2(palette.size())))[i]);}return new CompoundTag();
    }
    @Test void allTwentyOneCellsRetainCurrentOpenPowerLightAndEntityDataAndRepairOnce() {
        assertEquals(21,rows.size());
        for(var raw:rows){var row=raw.getAsJsonObject();var c=chunk(row,1);var props=c.getList("sections",10).getCompound(0).getCompound("block_states").getList("palette",10).getCompound(0).getCompound("Properties");
            props.putString("open","true");props.putString("powered","true");props.putString("glowing","true");props.putString("propagates_skylight","true");
            var beforeEntities=c.get("block_entities").copy();assertEquals("repaired",FramedFenceGateStartup.repairBlock(c,row));var p=row.getAsJsonArray("position");var result=block(c,p.get(0).getAsInt(),p.get(1).getAsInt(),p.get(2).getAsInt());
            assertEquals("framedblocks:framed_fence_gate",result.getString("Name"));var values=result.getCompound("Properties");assertEquals(6,values.size());assertFalse(values.contains("hinge"));assertFalse(values.contains("solid"));assertEquals(row.getAsJsonObject("source").getAsJsonObject("Properties").get("in_wall").getAsString(),values.getString("in_wall"));
            for(String key:List.of("facing","open","powered","glowing","propagates_skylight"))assertEquals(props.getString(key),values.getString(key));assertEquals(beforeEntities,c.get("block_entities"));
            var once=c.copy();assertEquals("already_correct",FramedFenceGateStartup.repairBlock(c,row));assertEquals(once,c);
        }
    }
    @Test void paletteBoundariesPreserveEveryOtherCell() {
        var row=rows.get(0).getAsJsonObject();
        for(int size:List.of(16,32,64)){var c=chunk(row,size);var bs=c.getList("sections",10).getCompound(0).getCompound("block_states");assertEquals("repaired",FramedFenceGateStartup.repairBlock(c,row));assertEquals(size+1,bs.getList("palette",10).size());var values=PaletteRepacker.unpack(bs.getLongArray("data"),Math.max(4,PaletteRepacker.ceilLog2(size+1)));for(int i=0;i<4096;i++)assertEquals(i==index(row)?size:size-1,values[i]);}
    }
    @Test void replacedReorientedAndChangedMaterialOrHingeArePreserved() {
        var row=rows.get(0).getAsJsonObject();
        for(String change:List.of("block","facing","hinge","camo","entity")){var c=chunk(row,1);var s=c.getList("sections",10).getCompound(0).getCompound("block_states").getList("palette",10).getCompound(0);var e=c.getList("block_entities",10).getCompound(0);
            switch(change){case "block"->s.putString("Name","minecraft:oak_fence_gate");case "facing"->s.getCompound("Properties").putString("facing","west");case "hinge"->s.getCompound("Properties").putString("hinge","right");case "camo"->e.getCompound("camo").getCompound("state").putString("Name","minecraft:diamond_block");case "entity"->e.putString("id","minecraft:chest");}
            var before=c.copy();assertTrue(FramedFenceGateStartup.repairBlock(c,row).endsWith("preserved"),change);assertEquals(before,c);
        }
    }
    @Test void legacyMappingKeepsAllThirtyTwoStatesAndNeverMatchesModernHingedGates()throws Exception {
        var parsed=MigrationPackSchema.parse(Files.newBufferedReader(Path.of("src/main/resources/migrations/city_framed_fence_gate.json")),"test");assertFalse(parsed.isError());var rules=parsed.pack().pack().rules();assertEquals(2,rules.size());
        var target=CityPreservationTest.metadata("framedblocks:framed_fence_gate",BlockStateProperties.HORIZONTAL_FACING,BlockStateProperties.OPEN,BlockStateProperties.POWERED,BlockStateProperties.IN_WALL,BooleanProperty.create("glowing"),BooleanProperty.create("propagates_skylight"));
        for(String facing:List.of("north","east","south","west"))for(String open:List.of("true","false"))for(String powered:List.of("true","false"))for(String wall:List.of("true","false")){
            var source=BlockStateTag.of("framedblocks:framed_gate",Map.of("facing",StringTag.valueOf(facing),"open",StringTag.valueOf(open),"powered",StringTag.valueOf(powered),"in_wall",StringTag.valueOf(wall)));
            var matching=rules.stream().filter(r->StateCondition.of(r.when()).matches(source)).toList();assertEquals(1,matching.size());assertEquals("framedblocks:framed_fence_gate",matching.get(0).to());assertEquals(Boolean.TRUE,matching.get(0).metadata().get("allow_existing_source"));
            var result=CompiledPropertyTransform.compile(matching.get(0).properties(),target).apply(source,target,null);for(String key:List.of("facing","open","powered","in_wall"))assertEquals(source.propertyValue(key),result.propertyValue(key));
        }
        var modern=BlockStateTag.of("framedblocks:framed_gate",Map.of("hinge",StringTag.valueOf("left"),"facing",StringTag.valueOf("north"),"open",StringTag.valueOf("false"),"powered",StringTag.valueOf("false")));
        assertTrue(rules.stream().noneMatch(r->StateCondition.of(r.when()).matches(modern)));
    }
    @Test void legacyItemNamesAndCountsSurviveAndModernHingedGateItemsAreUntouched() {
        var old=new CompoundTag();old.putString("id","framedblocks:framed_gate");old.putByte("Count",(byte)12);var tag=new CompoundTag();var display=new CompoundTag();display.putString("Name","{\"text\":\"Fence\"}");tag.put("display",display);old.put("tag",tag);var before=old.copy();
        var result=TradingPostMigration.item(old);assertEquals(before,old);assertEquals("framedblocks:framed_fence_gate",result.getString("id"));assertEquals(12,result.getInt("count"));assertTrue(result.getCompound("components").getString("minecraft:custom_name").contains("Fence"));
        old.putString("id","framedblocks:framed_gate_door");assertEquals("framedblocks:framed_gate",TradingPostMigration.item(old).getString("id"));
        var modern=result.copy();modern.putString("id","framedblocks:framed_gate");assertEquals(modern,TradingPostMigration.item(modern));
    }
    @Test void referenceRepairChangesOnlyTwentyOneCellsRetainsEntitiesResumesAndRollsBackExactly()throws Exception {
        Path reference=Path.of("../Server Files 1.21.1 LIVE/world-reference").toAbsolutePath().normalize();Path world=Files.createDirectory(temporary.resolve("world")),game=Files.createDirectory(temporary.resolve("game"));
        for(String name:List.of("level.dat","uid.dat"))Files.copy(reference.resolve(name),world.resolve(name));
        var selected=new LinkedHashMap<String,Set<Integer>>();rows.forEach(r->{var row=r.getAsJsonObject();selected.computeIfAbsent(row.get("region").getAsString(),key->new HashSet<>()).add(row.get("slot").getAsInt());});
        var before=new LinkedHashMap<Path,byte[]>();var decoded=new LinkedHashMap<String,GeometryRegion>();
        for(var entry:selected.entrySet()){String rel=entry.getKey();Path source=Path.of("build/framed-gate-reference-20261012").resolve(rel),dest=world.resolve(rel);Files.createDirectories(dest.getParent());Files.copy(source,dest);before.put(dest,Files.readAllBytes(dest));decoded.put(rel,new GeometryRegion(dest,entry.getValue()));}
        assertThrows(java.io.IOException.class,()->FramedFenceGateStartup.run(world,game,1));var committed=FramedFenceGateStartup.run(world,game,0);assertEquals("COMMITTED",committed.get("state").getAsString());var outcomes=committed.getAsJsonObject("blocks");assertEquals(21,outcomes.size());assertTrue(outcomes.entrySet().stream().allMatch(e->e.getValue().getAsString().equals("repaired")));
        int changed=0;
        for(var entry:decoded.entrySet()){var after=new GeometryRegion(world.resolve(entry.getKey()),selected.get(entry.getKey()));for(var ch:entry.getValue().chunks.entrySet()){
            var b=ch.getValue();var a=after.chunks.get(ch.getKey());assertEquals(b.get("block_entities"),a.get("block_entities"));var bc=b.copy();var ac=a.copy();bc.remove("sections");ac.remove("sections");assertEquals(bc,ac);
            for(var raw:b.getList("sections",10)){var section=(CompoundTag)raw;var bs=section.getCompound("block_states");var palette=bs.getList("palette",10);if(palette.isEmpty())continue;int[] values=palette.size()==1?new int[4096]:PaletteRepacker.unpack(bs.getLongArray("data"),Math.max(4,PaletteRepacker.ceilLog2(palette.size())));
                var as=a.getList("sections",10).stream().map(CompoundTag.class::cast).filter(s->s.getInt("Y")==section.getInt("Y")).findFirst().orElseThrow();var abs=as.getCompound("block_states");var ap=abs.getList("palette",10);int[] av=ap.size()==1?new int[4096]:PaletteRepacker.unpack(abs.getLongArray("data"),Math.max(4,PaletteRepacker.ceilLog2(ap.size())));
                var sectionBefore=section.copy();var sectionAfter=as.copy();sectionBefore.remove("block_states");sectionAfter.remove("block_states");assertEquals(sectionBefore,sectionAfter);
                for(int i=0;i<4096;i++)if(!palette.getCompound(values[i]).equals(ap.getCompound(av[i]))){changed++;int x=b.getInt("xPos")*16+i%16,y=section.getInt("Y")*16+i/256,z=b.getInt("zPos")*16+(i/16)%16;var position=new JsonArray();position.add(x);position.add(y);position.add(z);assertTrue(rows.asList().stream().map(JsonElement::getAsJsonObject).anyMatch(r->r.get("region").getAsString().equals(entry.getKey())&&r.get("position").equals(position)));assertEquals("framedblocks:framed_fence_gate",ap.getCompound(av[i]).getString("Name"));}
            }
        }}
        assertEquals(21,changed);var afterBytes=new LinkedHashMap<Path,byte[]>();
        for(Path p:before.keySet()){
            byte[] oldBytes=before.get(p),newBytes=Files.readAllBytes(p);afterBytes.put(p,newBytes);var selectedSlots=selected.get(world.relativize(p).toString().replace('\\','/'));
            for(int slot=0;slot<1024;slot++)if(!selectedSlots.contains(slot)){
                assertArrayEquals(Arrays.copyOfRange(oldBytes,4096+slot*4,4100+slot*4),Arrays.copyOfRange(newBytes,4096+slot*4,4100+slot*4));
                assertArrayEquals(record(oldBytes,slot),record(newBytes,slot));
            }
        }
        FramedFenceGateStartup.run(world,game,0);for(var e:afterBytes.entrySet())assertArrayEquals(e.getValue(),Files.readAllBytes(e.getKey()));
        var txn=new GeometryTransaction(world,game,FramedFenceGateStartup.DIRECTORY,FramedFenceGateStartup.PENDING,"test");txn.process(true,0);for(var e:before.entrySet())assertArrayEquals(e.getValue(),Files.readAllBytes(e.getKey()));
        var proof=new JsonObject();proof.addProperty("changedCells",changed);proof.addProperty("allBlockEntitiesRetained",true);proof.addProperty("otherDecodedCellsRetained",true);proof.addProperty("crashResume",true);proof.addProperty("repeatStartupNoChanges",true);proof.addProperty("exactRollback",true);proof.add("outcomes",outcomes);Files.writeString(Path.of("reports/framed-fence-gates-20261012/reference-repair-verification.json"),new GsonBuilder().setPrettyPrinting().create().toJson(proof));
    }
    static byte[] record(byte[] data,int slot){int o=((data[slot*4]&255)<<16)|((data[slot*4+1]&255)<<8)|(data[slot*4+2]&255);if(o==0)return new byte[0];int start=o*4096;int length=java.nio.ByteBuffer.wrap(data,start,4).getInt();return Arrays.copyOfRange(data,start,start+4+length);}
}
