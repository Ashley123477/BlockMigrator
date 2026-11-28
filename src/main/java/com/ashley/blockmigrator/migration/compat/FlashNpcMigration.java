package com.ashley.blockmigrator.migration.compat;

import com.google.gson.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;

/** Explicit offline export into the installed target's native serializer. Never runs on chunk load. */
public final class FlashNpcMigration {
    public static final String MARKER="crimeadditions:flashnpc";
    static Set<String> unavailableSkinUrls=Set.of();
    private FlashNpcMigration() {}
    public record Result(CompoundTag nativeNpc,List<String> issues,List<Map<String,Object>> items) {}
    public static Result convert(ServerLevel level,CompoundTag source,JsonObject graph) {
        if(!source.getString("id").equals("flashnpcs:npc"))throw new IllegalArgumentException("Expected Flash NPC");
        List<String> issues=new ArrayList<>();List<Map<String,Object>> items=new ArrayList<>();
        String id=source.getBoolean("slim")?"customnpcs:customnpcalex":"customnpcs:customnpc";
        var type=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(id)).orElseThrow();
        Entity npc=type.create(level);if(npc==null)throw new IllegalStateException("Target NPC factory failed");
        CompoundTag out=new CompoundTag();npc.saveWithoutId(out);out.putString("id",id);
        for(String key:List.of("UUID","Pos","Rotation","Motion","Health","Air","Fire","FallDistance","OnGround","PortalCooldown","AbsorptionAmount","LeftHanded","PersistenceRequired","CanPickUpLoot","HandDropChances","ArmorDropChances"))
            if(source.contains(key))out.put(key,source.get(key).copy());
        String name=source.contains("CustomName")?Component.Serializer.fromJson(source.getString("CustomName"),level.registryAccess()).getString():"";
        out.putString("Name",name);out.putString("Title","");out.remove("CustomName");
        out.putInt("ShowName",source.getBoolean("nameVisibility")?0:1);
        out.putBoolean("ShowLayers",true);out.putInt("Size",5);out.putInt("NpcVisible",0);
        String texture=source.getString("texture");
        out.putByte("UsingSkinUrl",(byte)(texture.isEmpty()?0:2));out.putString("SkinUrl",texture);
        // Flash's failed/empty skin fallback is Steve even when the geometry is slim.
        out.putString("Texture","minecraft:textures/entity/player/wide/steve.png");
        boolean sourceFallback=texture.isEmpty()||unavailableSkinUrls.contains(texture);
        if(sourceFallback){out.putByte("UsingSkinUrl",(byte)0);out.putString("Texture","crimeadditions:flashnpc_source_steve");}
        out.putInt("HealthRegen",0);out.putInt("CombatRegen",0);out.putInt("MaxHealth",20);out.putInt("AggroRange",0);
        out.putInt("SpawnCycle",3); // Source ambient creatures die permanently, with no CustomNPCs respawn timer.
        out.putString("NpcHurtSound","minecraft:entity.player.hurt");out.putString("NpcDeathSound","minecraft:entity.player.death");
        // Flash registers only LookAtPlayerGoal. No wander, swim, retaliation or attacks.
        out.putInt("OnAttack",3);out.putBoolean("AttackOtherFactions",false);out.putBoolean("DefendFaction",false);
        out.putInt("MovingState",0);out.putInt("StandingState",0);out.putBoolean("CanSwim",false);
        out.putBoolean("ReturnToStart",false);out.putBoolean("stopAndInteract",false);out.putInt("ActiveRange",8);
        out.putInt("MoveState",source.getBoolean("crouching")?4:source.getBoolean("sitting")?1:0);
        CompoundTag origin=source.getCompound("origin");out.putIntArray("StartPosNew",new int[]{origin.getInt("X"),origin.getInt("Y"),origin.getInt("Z")});
        out.putInt("FactionID",-1);out.putInt("Role",1);out.putInt("NpcJob",0);
        out.putBoolean("TraderIgnoreDamage",false);out.putBoolean("TraderIgnoreNBT",false);out.putString("TraderMarket","");
        ListTag weapons=new ListTag(),armor=new ListTag();
        ListTag hands=source.getList("HandItems",10),armors=source.getList("ArmorItems",10);
        for(int i=0;i<hands.size();i++)addItem(level,hands.getCompound(i),weapons,i,issues,items,"HandItems/"+i);
        for(int i=0;i<armors.size();i++)addItem(level,armors.getCompound(i),armor,3-i,issues,items,"ArmorItems/"+i);
        out.put("Weapons",weapons);out.put("Armor",armor);out.remove("HandItems");out.remove("ArmorItems");
        ListTag costs=new ListTag(),sold=new ListTag(),nativeRecipes=new ListTag();ListTag recipes=source.getCompound("Offers").getList("Recipes",10);
        for(int i=0;i<recipes.size();i++) {
            CompoundTag recipe=recipes.getCompound(i);
            CompoundTag nativeRecipe=new CompoundTag();
            for(String field:List.of("buyA","buyB","buyC","sellA","sellB","sellC")) {
                ListTag one=new ListTag();addItem(level,recipe.getCompound(field),one,0,issues,items,"Offers/"+i+"/"+field);
                if(!one.isEmpty()){var item=one.getCompound(0).copy();item.remove("Slot");nativeRecipe.put(field,item);}
            }
            nativeRecipes.add(nativeRecipe);
            // Materialize the representable subset as native trader data too.
            if(!nativeRecipe.contains("buyC")&&!nativeRecipe.contains("sellB")&&!nativeRecipe.contains("sellC")) {
                for(String field:List.of("buyA","buyB","sellA"))if(nativeRecipe.contains(field)) {
                    CompoundTag item=nativeRecipe.getCompound(field).copy();item.putByte("Slot",(byte)(field.equals("buyB")?i+18:i));
                    (field.equals("sellA")?sold:costs).add(item);
                }
            }
        }
        CompoundTag currency=new CompoundTag();currency.put("NpcMiscInv",costs);out.put("TraderCurrency",currency);
        CompoundTag sales=new CompoundTag();sales.put("NpcMiscInv",sold);out.put("TraderSold",sales);
        CompoundTag recovery=new CompoundTag();recovery.putInt("version",1);recovery.put("source",source.copy());
        recovery.putString("dialogueReference",source.getString("dialogue"));recovery.putInt("textColor",source.getInt("textColor"));
        recovery.put("trades",nativeRecipes);
        if(sourceFallback)recovery.putBoolean("sourceFallbackSkin",true);
        if(graph!=null)recovery.putString("graph",graph.toString());
        else if(!source.getString("dialogue").isEmpty())issues.add("Source dialogue unavailable; disabled, reference archived");
        out.getCompound("NeoForgeData").put(MARKER,recovery);
        // getCompound on absent key returns a detached compound.
        CompoundTag persistent=out.getCompound("NeoForgeData");persistent.put(MARKER,recovery);out.put("NeoForgeData",persistent);
        // Installed Mekanism only accepts >=1e-7 and serializes values above it.
        // All actual source values are baseline or zero; their exact legacy values
        // remain in recovery, with no harmful exposure to transfer.
        if(source.getCompound("ForgeCaps").getCompound("mekanism:radiation").getDouble("radiation")>1e-7
                &&net.neoforged.neoforge.registries.NeoForgeRegistries.ATTACHMENT_TYPES.containsKey(ResourceLocation.parse("mekanism:radiation"))) {
            var attachments=out.getCompound("neoforge:attachments");
            attachments.putDouble("mekanism:radiation",source.getCompound("ForgeCaps").getCompound("mekanism:radiation").getDouble("radiation"));
            out.put("neoforge:attachments",attachments);
        }
        npc.load(out);CompoundTag normalized=new CompoundTag();npc.saveWithoutId(normalized);normalized.putString("id",id);
        if(out.contains("neoforge:attachments")&&!out.getCompound("neoforge:attachments").equals(normalized.getCompound("neoforge:attachments")))throw new IllegalStateException("Target changed legacy radiation attachment");
        if(!normalized.getUUID("UUID").equals(source.getUUID("UUID")))throw new IllegalStateException("Target altered UUID");
        return new Result(normalized,List.copyOf(issues),List.copyOf(items));
    }
    static void addItem(ServerLevel level,CompoundTag old,ListTag list,int slot,List<String> issues,List<Map<String,Object>> ledger,String path) {
        if(old.isEmpty()||EmptyItemStackMigration.empty(old))return;
        CompoundTag wrapper=new CompoundTag();wrapper.put("item",old.copy());
        ApprovedItemMigration.migrate(wrapper);CompoundTag changed=wrapper.getCompound("item");
        if(changed.isEmpty()||EmptyItemStackMigration.empty(changed)) {
            issues.add("DEFERRED retired item "+path+": "+old.getString("id"));
            ledger.add(Map.of("path",path,"source",old.toString(),"status","deferred_retirement"));return;
        }
        var set=com.ashley.blockmigrator.MigrationManager.INSTANCE.current();
        if(set!=null&&!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(changed.getString("id")))) {
            var rule=set.match(changed.getString("id"),com.ashley.blockmigrator.migration.state.BlockStateTag.ofId(changed.getString("id")));
            if(rule!=null&&rule.targetId()!=null&&!rule.targetId().equals("minecraft:air"))changed.putString("id",rule.targetId());
        }
        // Share the complete production item pipeline, including mod-specific components.
        wrapper.put("item",changed);
        CompoundTag migrated=StandaloneMigration.items(wrapper,false);
        changed=migrated.getCompound("item");
        if(changed.isEmpty()||EmptyItemStackMigration.empty(changed)) {
            issues.add("DEFERRED item removed by existing pipeline "+path+": "+old.getString("id"));
            ledger.add(Map.of("path",path,"source",old.toString(),"status","deferred_retirement"));return;
        }
        CompoundTag converted=TradingPostMigration.item(changed);
        Optional<ItemStack> parsed=ItemStack.parse(level.registryAccess(),converted);
        if(parsed.isEmpty()||parsed.get().isEmpty()) {
            issues.add("DEFERRED invalid/unregistered item "+path+": "+old.getString("id"));
            ledger.add(Map.of("path",path,"source",old.toString(),"target",converted.toString(),"status","deferred_invalid"));return;
        }
        CompoundTag nativeItem=(CompoundTag)parsed.get().save(level.registryAccess());nativeItem.putByte("Slot",(byte)slot);list.add(nativeItem);
        ledger.add(Map.of("path",path,"source",old.toString(),"target",nativeItem.toString(),"status","converted"));
    }
}
