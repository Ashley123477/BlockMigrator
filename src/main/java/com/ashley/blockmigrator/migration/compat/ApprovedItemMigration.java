package com.ashley.blockmigrator.migration.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/** Approved inventory successors/removals; entity IDs without stack counts are untouched. */
final class ApprovedItemMigration {
    private ApprovedItemMigration() {}
    private static final Map<String,String> RENAMES=renames();
    private static Map<String,String> renames() {
        var map=new java.util.HashMap<String,String>(Map.of(
            "calemieconomy:wallet","ceconomy:wallet",
            "moa_decor_toys:dragondelender","moa_toys:p_ender_dragon",
            "moa_decor_toys:wither","moa_toys:p_wither",
            "moa_decor_toys:warden","moa_toys:p_warden",
            "itemfilters:tag","ftbfiltersystem:smart_filter"));
        try(var input=ApprovedItemMigration.class.getResourceAsStream("/approved_inventory_successors.json")) {
            if(input==null)throw new IllegalStateException("Missing approved inventory successor resource");
            var json=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            json.entrySet().forEach(entry->map.put(entry.getKey(),entry.getValue().getAsString()));
        } catch(java.io.IOException error) {throw new IllegalStateException("Cannot read approved inventory successors",error);}
        for(String name:List.of("amaranth","barley","bell_pepper","coffee","corn","eggplant","flax","green_bean",
                "hops","onion","peanut","radish","rice","sadiroot","spinach","strawberry","tea","tomato",
                "apple","bamboo","beetroot","carrot","potato","sugar_cane"))
            map.put("thermal:"+name+"_block","crimeadditions:"+name+"_block");
        for(String name:List.of("carrot_cake","chocolate_cake","spice_cake","potion_cake","phytosoil","phytosoil_tilled"))
            map.put("thermal:"+name,"crimeadditions:"+name);
        map.put("ae2:deepslate_quartz_ore","crimeadditions:deepslate_certus_quartz_ore");
        map.put("farmersdelight:basket","farmersdelight:wooden_basket");
        map.put("supplementaries:planter_rich","supplementaries:planter");
        map.put("thermal:gunpowder_block","quark:gunpowder_sack");
        map.put("tconstruct:gold_bars","supplementaries:gold_bars");
        map.put("tconstruct:bloodshroom_button","minecraft:crimson_button");
        map.put("tconstruct:earth_slime_crystal_block","ae2:quartz_block");
        map.put("tconstruct:budding_earth_slime_crystal","ae2:flawless_budding_quartz");
        map.put("tconstruct:earth_slime_crystal_cluster","ae2:quartz_cluster");
        map.put("tconstruct:ender_slime_crystal_cluster","minecraft:amethyst_cluster");
        for(String size:List.of("small","medium","large"))
            map.put("tconstruct:"+size+"_ender_slime_crystal_bud","minecraft:"+size+"_amethyst_bud");
        for(String material:List.of("clear","gold","reversed_gold","diamond","manyullyn","netherite"))
            map.put("tconstruct:"+material+"_item_frame","quark:glass_item_frame");
        for(String name:List.of("copper","silver","gold","platinum","diamond","netherite"))
        {
            map.put("calemieconomy:coin_stack_"+name,"ceconomy:"+name+"_coin_stack");
            map.put("calemieconomy:coin_"+name,"ceconomy:"+name+"_coin");
        }
        map.put("calemieconomy:raritanium","ceconomy:raritanium");
        map.put("calemieconomy:bank","ceconomy:bank_item");
        map.put("calemieconomy:money_bag_cheap","ceconomy:cheap_money_bag");
        map.put("calemieconomy:money_bag_rich","ceconomy:rich_money_bag");
        for(String name:List.of("hop","hop_seeds","dry_seeds","mug","keg","sun_pale_ale","digger_bitter","nether_porter",
                "wither_stout","magnet_pilsner","drowned_ale","night_rauch","ice_beer","kvass","leprechaun_cider","chorus_ale","nether_star_lager")) {
            map.put("alcocraft:"+name,"alcocraftplus:"+name);
            if(!List.of("hop","hop_seeds","dry_seeds","keg","mug").contains(name))map.put("alcocraft:spruce_mug_"+name,"alcocraftplus:"+name);
        }
        map.put("alcocraft:spruce_mug","alcocraftplus:mug");
        map.put("alcocraft:spruce_mug_empty","alcocraftplus:mug");
        map.put("alcocraft:spruce_keg","alcocraftplus:keg");
        map.put("thermal:coffee_seeds","createcafe:coffee_seeds");
        map.put("thermal:corn_seeds","culturaldelights:corn_kernels");
        map.put("thermal:eggplant_seeds","culturaldelights:eggplant_seeds");
        map.put("thermal:flax_seeds","supplementaries:flax_seeds");
        map.put("thermal:hops_seeds","alcocraftplus:hop_seeds");
        map.put("thermal:onion_seeds","farmersdelight:onion");
        map.put("thermal:rice_seeds","farmersdelight:rice");
        map.put("thermal:strawberry_seeds","neapolitan:strawberry_pips");
        map.put("thermal:tomato_seeds","farmersdelight:tomato_seeds");
        map.put("thermal:corn","culturaldelights:corn_cob");
        map.put("thermal:eggplant","culturaldelights:eggplant");
        map.put("thermal:onion","farmersdelight:onion");
        map.put("thermal:rice","farmersdelight:rice");
        map.put("thermal:tomato","farmersdelight:tomato");
        map.put("thermal:coffee","createcafe:coffee_fruit");
        map.put("thermal:flax","supplementaries:flax");
        map.put("thermal:hops","alcocraftplus:hop");
        map.put("thermal:strawberry","neapolitan:strawberries");
        map.put("thermal:tea","delightful:green_tea_leaf");
        map.put("thermal:silver_dust","immersiveengineering:dust_silver");
        map.put("farmersdelight:apple_salad","farmersdelight:fruit_salad");
        map.put("nifty:blueberries","nifty:blueberry");
        map.put("minecraft:axalea_leaves","minecraft:azalea_leaves");
        map.put("minecraft:flowering_axalea_leaves","minecraft:flowering_azalea_leaves");
        map.put("minecraft:slimeball","minecraft:slime_ball");
        for(String name:List.of("stone_chair","stone_bedside_cabinet","andesite_desk","andesite_desk_cabinet"))
            map.put("cfm:"+name,"nfm:"+name);
        return Map.copyOf(map);
    }
    private static final Set<String> REMOVED=Set.of("tconstruct:plate_cast","waterframes:frame","flashnpcs:npc_editor","thermal:satchel","thermal:rich_slag",
            "thermal:machine_pulverizer","thermal:machine_pyrolyzer","thermal:machine_press","thermal:dynamo_magmatic","thermal:dynamo_stirling",
            "tconstruct:scorched_fuel_tank","tconstruct:scorched_fuel_gauge","tconstruct:seared_fuel_tank","tconstruct:seared_fuel_gauge",
            "tconstruct:seared_ingot_tank","tconstruct:seared_ingot_gauge","tconstruct:tinkers_anvil","tconstruct:scorched_anvil","cgm:workbench","tconstruct:part_builder",
            "thermal:explosive_grenade","dustrial_decor:cardboard","ashleyscrimeadditions:baton","ashleyscrimeadditions:fat_blunt",
            "ashleyscrimeadditions:green_keycard","ashleyscrimeadditions:prison_keycard","ashleyscrimeadditions:prison_boots",
            "ashleyscrimeadditions:prison_bottoms","ashleyscrimeadditions:prison_shirt");
    private static final String WALLET_CURRENCY="ceconomy:wallet_currency";
    private static final Set<String> CROPS=Set.of("amaranth","barley","bell_pepper","coffee","corn","eggplant","flax","green_bean",
            "hops","onion","peanut","radish","rice","sadiroot","spinach","strawberry","tea","tomato","frost_melon_slice",
            "frost_melon_seeds","slime_mushroom_spores","cooked_eggplant");
    private static final Set<String> TOOLS=Set.of("broad_axe","cleaver","crossbow","dagger","excavator","hand_axe","kama","mattock",
            "pickadze","pickaxe","scythe","sledge_hammer","sword","vein_hammer","bow_limb","bowstring","broad_blade","hammer_head",
            "large_plate","tool_binding","tough_handle","pattern","repair_kit","bronze_reinforcement","cobalt_reinforcement","iron_reinforcement");
    static boolean removed(String id){
        if(neonTarget(id)!=null)return false;
        if(REMOVED.contains(id)||"minecraft:air".equals(RENAMES.get(id)))return true;
        if(id.startsWith("simpleplanes:")||id.startsWith("cgm:")||id.startsWith("additionalguns:")||id.startsWith("buddycards:")||id.startsWith("neoncraft2:")
                ||id.startsWith("sophisticatedbackpacks:")&&id.endsWith("backpack")||id.startsWith("bettershears3:"))return true;
        String path=id.substring(id.indexOf(':')+1);
        if(id.startsWith("tconstruct:"))return !RENAMES.containsKey(id);
        if(id.startsWith("thermal:"))return !RENAMES.containsKey(id)&&(CROPS.contains(path)|| (path.endsWith("_seeds")&&CROPS.contains(path.substring(0,path.length()-6)))
                ||path.startsWith("machine_")||path.startsWith("dynamo_")||path.equals("device_water_gen"));
        return storageDisk(id);
    }
    static boolean storageDisk(String id){
        return id.startsWith("ae2things:disk_drive_")||id.startsWith("ae2:item_storage_cell_")||id.startsWith("ae2:fluid_storage_cell_")
                ||id.startsWith("ae2:portable_item_cell_")||id.startsWith("ae2:portable_fluid_cell_")||id.equals("ae2:creative_storage_cell");
    }
    static String neonTarget(String id){
        if(!id.matches("neoncraft2:wallneon_(letter_[a-z]|number_[0-9]|arrow_(down|left|right|up))_(white|red|blue|green|yellow|orange|pink|purple)"))return null;
        String path=id.substring("neoncraft2:wallneon_".length());return "crimeadditions:neon_"+path.substring(0,path.lastIndexOf('_'));
    }
    static boolean handles(String id){return RENAMES.containsKey(id)||neonTarget(id)!=null||removed(id)||id.startsWith("car:");}
    static Outcome migrateChunk(CompoundTag chunk) {
        CompoundTag wrapper=new CompoundTag();wrapper.put("block_entities",chunk.getList("block_entities",Tag.TAG_COMPOUND));
        var outcome=migrate(wrapper);
        if(outcome.changed())chunk.put("block_entities",wrapper.get("block_entities"));
        return outcome;
    }
    record Outcome(int renamed,int removed,List<String> warnings) {
        boolean changed(){return renamed+removed>0;}
    }
    static Outcome migrate(CompoundTag root) {
        return migrate(root,id->BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id)),
                id->BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(ResourceLocation.parse(id)));
    }
    static Outcome migrate(CompoundTag root,Predicate<String> registered,Predicate<String> components) {
        if(!contains(root,0))return new Outcome(0,0,List.of());
        var warnings=new ArrayList<String>();int[] counts={0,0};
        CompoundTag result=(CompoundTag)visit(root,0,registered,components,counts,warnings,"",false);
        if(counts[0]+counts[1]>0) {
            for(String key:new ArrayList<>(root.getAllKeys()))root.remove(key);
            for(String key:result.getAllKeys())root.put(key,result.get(key));
        }
        return new Outcome(counts[0],counts[1],List.copyOf(warnings));
    }
    private static boolean item(CompoundTag tag) {
        return SavedPayloadClassification.isItem(tag,"");
    }
    private static boolean contains(Tag tag,int depth) {
        if(depth>64)return false;
        if(tag instanceof CompoundTag c) {
            if(c.getString("Name").equals("tconstruct:smeltery_controller"))return true;
            if(c.getString("id").equals("create:copycat")&&c.getCompound("Material").getString("Name").equals("chipped:blackstone_48"))return true;
            if(item(c)&&(handles(c.getString("id")) || CreateSchematicItemMigration.fix(c.copy())))return true;
            for(String key:c.getAllKeys())if(contains(c.get(key),depth+1))return true;
        } else if(tag instanceof ListTag list)for(Tag child:list)if(contains(child,depth+1))return true;
        return false;
    }
    private static boolean tradingPost(CompoundTag tag) {
        String id=tag.getString("id");return id.equals("calemieconomy:trading_post")||id.equals("ceconomy:trading_post");
    }
    private static boolean delete(String id,boolean protectedTrade) {
        if(id.startsWith("car:"))return protectedTrade;
        boolean exception=id.equals("dustrial_decor:cardboard")||id.startsWith("cgm:")||id.startsWith("additionalguns:")
                ||id.startsWith("car:")||id.startsWith("simpleplanes:")||id.startsWith("tconstruct:")||id.startsWith("neoncraft2:")
                ||id.startsWith("thermal:")&&(id.endsWith("_seeds")||CROPS.contains(id.substring("thermal:".length())));
        return removed(id)&&(!protectedTrade||exception);
    }
    private static Tag visit(Tag tag,int depth,Predicate<String> registered,Predicate<String> components,int[] counts,List<String> warnings,String field,boolean protectedTrade) {
        if(depth>64)return tag.copy();
        if(tag instanceof ListTag list) {
            var result=new ListTag();
            for(Tag child:list) {
                if(child instanceof CompoundTag c) {
                    boolean direct=item(c)&&delete(c.getString("id"),protectedTrade);
                    boolean container=c.contains("slot",Tag.TAG_ANY_NUMERIC)&&item(c.getCompound("item"))
                            &&delete(c.getCompound("item").getString("id"),protectedTrade);
                    if(direct||container) {
                        counts[1]++;
                        if(field.equals("HandItems")||field.equals("ArmorItems"))result.add(new CompoundTag());
                        continue;
                    }
                }
                result.add(visit(child,depth+1,registered,components,counts,warnings,field,protectedTrade));
            }
            return result;
        }
        if(!(tag instanceof CompoundTag original))return tag.copy();
        protectedTrade=protectedTrade||tradingPost(original);
        if(!protectedTrade&&original.getString("Name").equals("tconstruct:smeltery_controller")) {
            var air=new CompoundTag();air.putString("Name","minecraft:air");counts[1]++;return air;
        }
        if(item(original) && delete(original.getString("id"),protectedTrade)) {
            counts[1]++;return new CompoundTag();
        }
        CompoundTag result=original.copy();
        for(String key:original.getAllKeys()) {
            if (!SavedPayloadClassification.archived(key))
                result.put(key,visit(original.get(key),depth+1,registered,components,counts,warnings,key,protectedTrade));
        }
        if(result.getString("id").equals("create:copycat")&&result.getCompound("Material").getString("Name").equals("chipped:blackstone_48")) {
            if(registered.test("chipped:stacked_blackstone_bricks")) {
                result.getCompound("Material").putString("Name","chipped:stacked_blackstone_bricks");counts[0]++;
            } else warnings.add("Copycat material successor unavailable; kept original: chipped:blackstone_48");
        }
        if(!item(result))return result;
        if(CreateSchematicItemMigration.fix(result))counts[0]++;
        String id=result.getString("id"),target=RENAMES.get(id);
        String neon=neonTarget(id);if(neon!=null)target=neon;
        if(protectedTrade&&removed(id)) {
            warnings.add("Trading-post item excluded from approved removals; needs registered successor: "+id);return result;
        }
        if(target==null)return result;
        if(!registered.test(target) || (id.equals("calemieconomy:wallet") && !components.test(WALLET_CURRENCY))) {
            warnings.add("Approved item successor unavailable; kept original: "+id);return result;
        }
        CompoundTag data=result.contains("tag",Tag.TAG_COMPOUND)?result.getCompound("tag")
                :result.getCompound("components").getCompound("minecraft:custom_data");
        if(id.equals("itemfilters:tag") && data.getAllKeys().stream().anyMatch(key->!key.equals("display"))) {
            warnings.add("Configured legacy Item Filters tag needs rule conversion; kept original");return result;
        }
        if(id.equals("calemieconomy:wallet") && data.contains("Currency")
                && (!data.contains("Currency",Tag.TAG_COMPOUND)
                    || !data.getCompound("Currency").contains("Amount",Tag.TAG_ANY_NUMERIC))) {
            warnings.add("Malformed legacy wallet currency; kept original");return result;
        }
        result.putString("id",target);
        CompoundTag converted=TradingPostMigration.item(result);
        if(result.contains("Slot"))converted.put("Slot",result.get("Slot").copy());
        if(neon!=null) {
            var modern=converted.getCompound("components");var state=modern.getCompound("minecraft:block_state");
            state.putString("color",id.substring(id.lastIndexOf('_')+1));modern.put("minecraft:block_state",state);converted.put("components",modern);
        }
        if(id.equals("thermal:potion_cake")) {
            CompoundTag modern=converted.getCompound("components");
            if(!modern.contains("minecraft:potion_contents")) modern.put("minecraft:potion_contents",PotionCakeMigration.contents(data));
            converted.put("components",modern);
        }
        if(id.equals("calemieconomy:wallet")) {
            CompoundTag modern=converted.getCompound("components");
            if(!modern.contains(WALLET_CURRENCY))modern.putLong(WALLET_CURRENCY,data.getCompound("Currency").getLong("Amount"));
            converted.put("components",modern);
        }
        counts[0]++;return converted;
    }
}
