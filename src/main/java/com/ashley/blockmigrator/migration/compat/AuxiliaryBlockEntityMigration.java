package com.ashley.blockmigrator.migration.compat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/** Runs after accepted palette changes; converts sign text and renamed mod entity IDs. */
public final class AuxiliaryBlockEntityMigration {
    private AuxiliaryBlockEntityMigration() {}
    public record Outcome(int signs, int renamedEntities, List<String> warnings) {
        public boolean changed() { return signs + renamedEntities > 0; }
    }

    public static Outcome migrate(CompoundTag chunk, CompatibilitySnapshot snapshot) {
        return migrate(chunk, snapshot, null);
    }

    public static Outcome migrate(CompoundTag chunk, CompatibilitySnapshot snapshot,
            com.ashley.blockmigrator.migration.compile.CompiledMigrationSet set) {
        ListTag originals = chunk.getList("block_entities", Tag.TAG_COMPOUND);
        ListTag replacements = null;
        List<String> warnings = new ArrayList<>();
        var obsolete = new java.util.HashSet<Integer>();
        int signs = 0, renamed = 0;
        for (int i = 0; i < originals.size(); i++) {
            CompoundTag original = originals.getCompound(i);
            String id = original.getString("id");
            if(id.equals("car:gas_station") && FramedBlocksMigration.blockAt(chunk,original).equals("nifty:gas_pump")
                    && "nifty:gas_pump".equals(snapshot.entityByBlock().get("nifty:gas_pump"))) {
                if(replacements==null)replacements=originals.copy();
                replacements.set(i,GasPumpMigration.convert(original,"nifty:gas_pump"));renamed++;
                continue;
            }
            if(id.equals("immersiveengineering:alloysmelter_master")||id.equals("immersiveengineering:alloysmelter_dummy")) {
                try {
                    var entity=original.copy();ImmersiveAlloyMigration.convert(entity,FramedBlocksMigration.blockAt(chunk,original),snapshot);
                    if(replacements==null)replacements=originals.copy();replacements.set(i,entity);renamed++;
                } catch(RuntimeException failure) {warnings.add("IE alloy entity retained at "+position(original)+": "+failure.getMessage());}
                continue;
            }
            if(id.equals("fantasyfurniture:decorations/bone_skull_blossoms")
                    && FramedBlocksMigration.blockAt(chunk,original).equals("fantasyfurniture_bone:wither/skull")
                    && snapshot.statelessBlocks().contains("fantasyfurniture_bone:wither/skull")) {
                try {
                    if(original.contains("ApexData") && (!original.contains("ApexData",Tag.TAG_COMPOUND)||!original.getCompound("ApexData").isEmpty()))throw new IllegalArgumentException("Unsupported Fantasy Furniture ApexData");
                    var checked=original.copy();checked.remove("ApexData");ObsoleteDecorEntityMigration.validateStatic(checked);
                    ObsoleteDecorEntityMigration.recover(chunk,checked);obsolete.add(i);renamed++;
                }catch(RuntimeException failure){warnings.add("Fantasy skull entity retained at "+position(original)+": "+failure.getMessage());}
                continue;
            }
            if (id.equals("supplementaries:goblet")) {
                var fluid = original.getCompound("FluidHolder");
                if (!fluid.contains("id") && fluid.getString("Fluid").equals("minecraft:empty")
                        && fluid.contains("Count",Tag.TAG_ANY_NUMERIC) && fluid.getInt("Count") == 0) {
                    var copy=original.copy(); var modern=new CompoundTag();
                    modern.putString("id","moonlight:empty"); modern.putInt("count",0);
                    copy.remove("FluidHolder");copy.put("fluid",modern);
                    if(replacements==null)replacements=originals.copy();replacements.set(i,copy);renamed++;
                }
                continue;
            }
            boolean economy = id.equals("calemieconomy:bank") || id.equals("calemieconomy:currency_network_cable");
            boolean pipe = id.equals("pipez:fluid_pipe");
            if (id.equals("supplementaries:wall_lantern")
                    && FramedBlocksMigration.blockAt(chunk, original).equals("supplementaries:sconce_wall")) {
                warnings.add("Wall lantern at " + position(original) + ": sconce replacement cannot render its saved Lantern variant "
                        + original.getCompound("Lantern").getString("Name")
                        + " or IsRedstone behavior; original block entity retained in input, requires a compatibility block for full recovery");
            }
            boolean mine = id.equals("calemicrime:mine_generator") || id.equals("cplots:mine_generator");
            boolean plots = id.startsWith("calemicrime:") && java.util.Set.of("region_protector","rent_acceptor","mine_generator").contains(id.substring(id.indexOf(':')+1))
                    && FramedBlocksMigration.blockAt(chunk,original).equals("cplots:"+id.substring(id.indexOf(':')+1));
            boolean basket = id.equals("farmersdelight:basket")
                    && FramedBlocksMigration.blockAt(chunk, original).equals("farmersdelight:wooden_basket")
                    && id.equals(snapshot.entityByBlock().get("farmersdelight:wooden_basket"));
            boolean keg = id.startsWith("alcocraft:")
                    && FramedBlocksMigration.blockAt(chunk, original).equals("alcocraftplus:keg");
            boolean furniture = id.startsWith("cfm:")
                    && (FramedBlocksMigration.blockAt(chunk, original).startsWith("nfm:")
                    || FramedBlocksMigration.blockAt(chunk, original).startsWith("cfm:")
                    && FramedBlocksMigration.blockAt(chunk, original).endsWith("_trampoline"));
            boolean potionCake = id.equals("thermal:potion_cake")
                    && FramedBlocksMigration.blockAt(chunk, original).equals("crimeadditions:potion_cake");
            boolean movedDecor = (id.equals("supplementaries:ceiling_banner") || id.equals("supplementaries:hanging_flower_pot"))
                    && FramedBlocksMigration.blockAt(chunk, original).startsWith("amendments:");
            boolean canvas = id.equals("farmersdelight:canvas_sign") && snapshot.entityIds().contains(id);
            boolean framedSign = id.equals("framedblocks:framed_sign")
                    && snapshot.framedEntityIds().contains(id)
                    && id.equals(snapshot.framedEntityByBlock().get(FramedBlocksMigration.blockAt(chunk,original)))
                    && FramedSignTextMigration.hasLegacyText(original);
            boolean hanging = SupplementariesSignMigration.isLegacyId(id);
            boolean waySign = id.equals("supplementaries:sign_post")
                    && snapshot.entityIds().contains("supplementaries:way_sign");
            boolean trading = id.equals("calemieconomy:trading_post")
                    && snapshot.entityIds().contains("ceconomy:trading_post");
            boolean renamedMod = id.startsWith("engineersdecor:") || id.startsWith("moa_decor_")
                    || id.startsWith("neoncraft2:") || id.startsWith("fantasyfurniture:") || keg || furniture || potionCake || movedDecor || plots;
            if (!canvas && !framedSign && !hanging && !renamedMod && !trading && !waySign && !mine && !economy && !pipe && !basket) continue;
            CompoundTag entity = original.copy();
            try {
                if (pipe) {
                    String target="mekanism:advanced_mechanical_pipe";
                    if (!FramedBlocksMigration.blockAt(chunk,entity).equals(target) || !target.equals(snapshot.entityByBlock().get(target))) {
                        warnings.add("No verified Mechanical Pipe entity target at "+position(entity));continue;
                    }
                    PipezMigration.convert(entity,warnings);
                }
                if (economy) {
                    String block=FramedBlocksMigration.blockAt(chunk,entity);
                    String target=id.equals("calemieconomy:bank") ? "ceconomy:bank" : "ceconomy:currency_network_cable";
                    if (!block.startsWith("ceconomy:") || !target.equals(snapshot.entityByBlock().get(block))) {
                        warnings.add("No verified economy entity target for "+id+" at "+position(entity));continue;
                    }
                    EconomyInfrastructureMigration.convert(entity,set,warnings);
                }
                if (plots && id.equals("calemicrime:region_protector")) ProtectorLegacyGeometryMigration.convert(entity);
                if (mine && FramedBlocksMigration.blockAt(chunk, entity).equals("cplots:mine_generator")
                        && "cplots:mine_generator".equals(snapshot.entityByBlock().get("cplots:mine_generator")))
                    MineGeneratorLegacyMigration.convert(entity);
                if (mine || furniture || basket) RecoveryInventoryMigration.inventory(entity, set, false);
                if (keg) RecoveryInventoryMigration.keg(entity, set);
                if (potionCake && !entity.contains("potion")) entity.put("potion",PotionCakeMigration.contents(entity.getCompound("Potion")));
                if (movedDecor) entity = AmendmentsDecorMigration.convert(entity, set);
                if (waySign) {
                    if (!FramedBlocksMigration.blockAt(chunk, entity).equals("supplementaries:way_sign")) continue;
                    WaySignMigration.convert(entity);
                }
                if (trading) {
                    if (!FramedBlocksMigration.blockAt(chunk, entity).equals("ceconomy:trading_post")) continue;
                    TradingPostMigration.convert(entity);
                    if (!entity.hasUUID("OwnerID") && !entity.getString("OwnerName").isEmpty()) {
                        warnings.add("Trading post at " + position(entity) + ": owner name retained but old data has no owner UUID; review ownership before use");
                    }
                }
                if (canvas && !entity.contains("front_text") && hasLegacyText(entity)) {
                    entity.put("front_text", text(entity, false));
                    if (!entity.contains("back_text")) entity.put("back_text", emptyText());
                }
                if (framedSign) FramedSignTextMigration.convert(entity);
                if (hanging) {
                    String block = FramedBlocksMigration.blockAt(chunk, entity);
                    if (!block.startsWith("minecraft:") || !block.endsWith("hanging_sign")
                            || !snapshot.entityIds().contains("minecraft:hanging_sign")) continue;
                    CompoundTag holder = entity.getCompound("TextHolder");
                    if (!entity.contains("front_text")) entity.put("front_text", text(holder, true));
                    if (!entity.contains("back_text")) entity.put("back_text", entity.getCompound("front_text").copy());
                    if (!entity.getList("Items", Tag.TAG_COMPOUND).isEmpty()) {
                        ObsoleteDecorEntityMigration.recover(chunk, entity);
                        entity.remove("Items");
                    }
                    entity.putString("id", "minecraft:hanging_sign");
                }
                if (renamedMod) {
                    String block = FramedBlocksMigration.blockAt(chunk, entity);
                    String target = snapshot.entityByBlock().get(block);
                    if (target == null) {
                        if ((id.startsWith("moa_decor_bath:") || id.startsWith("engineersdecor:"))
                                && snapshot.statelessBlocks().contains(block)
                                && (block.startsWith("moa_bath:") || block.startsWith("immersive_engineer_decor_controls_tool_reforged:"))) {
                            ObsoleteDecorEntityMigration.validateStatic(entity);
                            ObsoleteDecorEntityMigration.recover(chunk,entity);
                            obsolete.add(i);renamed++;continue;
                        }
                        warnings.add("No verified block entity type for " + id + " at " + position(entity));
                        continue;
                    }
                    CompoundTag tetraOutput = null;
                    if (id.equals("engineersdecor:tet_metal_crafting_table")
                            && block.equals("immersive_engineer_decor_controls_tool_reforged:metal_crafting_table")) {
                        tetraOutput = entity.copy();var recover = new ListTag();var keep = new ListTag();
                        for (Tag raw : entity.getList("Items",Tag.TAG_COMPOUND)) {
                            if (((CompoundTag)raw).getInt("Slot") == 10) recover.add(raw.copy());
                            else keep.add(raw.copy());
                        }
                        tetraOutput.put("Items",recover);
                        entity.put("Items",keep);
                    }
                    RecoveryInventoryMigration.inventory(entity,set,false);
                    if(id.startsWith("fantasyfurniture:"))FantasyFurnitureInventoryMigration.convert(entity,target);
                    // Drop slot 10 only after every conversion that can throw: a failure above keeps
                    // the original entity (slot 10 included), so dropping earlier would duplicate it.
                    if (tetraOutput != null) ObsoleteDecorEntityMigration.recover(chunk,tetraOutput);
                    entity.putString("id", target);
                }
                if (!entity.equals(original)) {
                    if (replacements == null) replacements = originals.copy();
                    replacements.set(i, entity);
                    if (renamedMod || trading || mine || economy || pipe || basket) renamed++; else signs++;
                }
            } catch (RuntimeException e) {
                warnings.add("Entity " + id + " at " + position(original) + " left unchanged: " + e.getMessage());
            }
        }
        if (!obsolete.isEmpty()) {
            var kept=new ListTag();
            for(int i=0;i<originals.size();i++)if(!obsolete.contains(i))kept.add((replacements==null?originals:replacements).get(i));
            chunk.put("block_entities",kept);
        } else if (replacements != null) chunk.put("block_entities", replacements);
        return new Outcome(signs, renamed, List.copyOf(warnings));
    }

    private static String position(CompoundTag tag) {
        return tag.getInt("x") + "," + tag.getInt("y") + "," + tag.getInt("z");
    }

    private static boolean hasLegacyText(CompoundTag tag) {
        for (int i = 1; i <= 4; i++) if (tag.contains("Text" + i, Tag.TAG_STRING)) return true;
        return false;
    }

    private static CompoundTag emptyText() { return text(new CompoundTag(), false); }

    static CompoundTag text(CompoundTag old, boolean sevenLines) {
        CompoundTag text = new CompoundTag();
        boolean reflow = sevenLines && java.util.stream.IntStream.rangeClosed(5, 7)
                .anyMatch(i -> !blank(line(old, "Text", i)));
        ListTag messages = new ListTag();
        ListTag filtered = new ListTag();
        boolean hasFiltered = false;
        for (int row = 1; row <= 4; row++) {
            int start = reflow ? row * 2 - 1 : row;
            String message = line(old, "Text", start);
            String filteredMessage = old.contains("FilteredText" + start, Tag.TAG_STRING)
                    ? line(old, "FilteredText", start) : message;
            hasFiltered |= old.contains("FilteredText" + start, Tag.TAG_STRING);
            if (reflow && start < 7) {
                String next = line(old, "Text", start + 1);
                message = join(message, next);
                filteredMessage = join(filteredMessage, old.contains("FilteredText" + (start + 1), Tag.TAG_STRING)
                        ? line(old, "FilteredText", start + 1) : next);
                hasFiltered |= old.contains("FilteredText" + (start + 1), Tag.TAG_STRING);
            }
            messages.add(StringTag.valueOf(message));
            filtered.add(StringTag.valueOf(filteredMessage));
        }
        text.put("messages", messages);
        if (hasFiltered) text.put("filtered_messages", filtered);
        text.putString("color", old.contains("Color", Tag.TAG_STRING) ? old.getString("Color") : "black");
        text.putBoolean("has_glowing_text", old.getBoolean("GlowingText"));
        return text;
    }

    private static String line(CompoundTag tag, String prefix, int index) {
        if (!tag.contains(prefix + index, Tag.TAG_STRING)) return "{\"text\":\"\"}";
        String json = tag.getString(prefix + index);
        var parsed = JsonParser.parseString(json);
        if (parsed.isJsonNull()) return "{\"text\":\"\"}";
        return json;
    }

    private static boolean blank(String json) {
        var parsed = JsonParser.parseString(json);
        return json.isBlank() || (parsed.isJsonPrimitive() && parsed.getAsString().isBlank())
                || (parsed.isJsonObject() && parsed.getAsJsonObject().size() == 1
                && parsed.getAsJsonObject().has("text") && parsed.getAsJsonObject().get("text").getAsString().isBlank());
    }

    private static String join(String a, String b) {
        if (blank(b)) return a;
        if (blank(a)) return b;
        JsonObject joined = new JsonObject();
        joined.addProperty("text", "");
        JsonArray extra = new JsonArray();
        extra.add(JsonParser.parseString(a));
        JsonObject space = new JsonObject();
        space.addProperty("text", " ");
        extra.add(space);
        extra.add(JsonParser.parseString(b));
        joined.add("extra", extra);
        return joined.toString();
    }
}
