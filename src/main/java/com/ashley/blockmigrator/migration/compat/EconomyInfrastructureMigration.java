package com.ashley.blockmigrator.migration.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import java.util.List;
import com.ashley.blockmigrator.migration.compile.CompiledMigrationSet;

/** Schemas inspected in standalone CEconomy 1.0.2 source and installed bytecode. */
final class EconomyInfrastructureMigration {
    private EconomyInfrastructureMigration() {}
    static boolean repairReversedBankSlots(CompoundTag entity) {
        if(!entity.getString("id").equals("ceconomy:bank"))return false;
        var inventory=entity.getCompound("Inventory");var stock=inventory.getList("Items",Tag.TAG_COMPOUND);
        if(stock.isEmpty())return false;
        var slots=new java.util.HashSet<Integer>();
        for(Tag raw:stock) {
            var item=(CompoundTag)raw;int slot=item.getInt("Slot");String id=item.getString("id");
            boolean oldCoinSlot=slot==0&&java.util.Set.of("ceconomy:copper_coin","ceconomy:silver_coin","ceconomy:gold_coin",
                    "ceconomy:platinum_coin","ceconomy:diamond_coin","ceconomy:netherite_coin").contains(id);
            boolean oldWalletSlot=slot==1&&id.equals("ceconomy:wallet");
            if(!slots.add(slot)||(!oldCoinSlot&&!oldWalletSlot))return false;
        }
        // Only the proven inverse layout qualifies; mixed/occupied layouts are never merged or overwritten.
        var fixed=stock.copy();for(Tag raw:fixed){var item=(CompoundTag)raw;item.putByte("Slot",(byte)(1-item.getInt("Slot")));}
        inventory.put("Items",fixed);return true;
    }
    static void convert(CompoundTag entity, CompiledMigrationSet set, List<String> warnings) {
        String old = entity.getString("id");
        if (old.equals("calemieconomy:bank")) {
            if (entity.contains("Items", Tag.TAG_LIST)) {
                for (Tag raw : entity.getList("Items", Tag.TAG_COMPOUND)) {
                    if (((CompoundTag)raw).getInt("Slot") > 1) throw new IllegalArgumentException("Bank inventory exceeds target two-slot capacity");
                }
            }
            if (!entity.contains("blockmigrator:legacy_economy")) entity.put("blockmigrator:legacy_economy", entity.copy());
            if (entity.contains("Currency", Tag.TAG_COMPOUND)) {
                entity.putLong("Currency", entity.getCompound("Currency").getLong("Amount"));
            }
            if (!entity.contains("Inventory", Tag.TAG_COMPOUND)) {
                // Old menu: coins=0, wallet=1. Standalone CEconomy: wallet=0, valuables=1.
                for(Tag raw:entity.getList("Items",Tag.TAG_COMPOUND)) {
                    var stack=(CompoundTag)raw;
                    int slot=stack.getInt("Slot");
                    if(slot<0 || slot>1)throw new IllegalArgumentException("Invalid legacy bank slot");
                    stack.putByte("Slot",(byte)(1-slot));
                }
                RecoveryInventoryMigration.inventory(entity,set,false);
                var inventory=new CompoundTag();inventory.putInt("Size",2);
                inventory.put("Items",entity.getList("Items",Tag.TAG_COMPOUND).copy());
                entity.put("Inventory",inventory);
            }
            entity.putString("id","ceconomy:bank");
            // OnlyBank is a transient network scan result, not a deposit flag. TransactionAmount
            // is the old UI's selected transfer amount, not pending currency or a bank balance.
        } else {
            if (!entity.contains("blockmigrator:legacy_economy")) entity.put("blockmigrator:legacy_economy",entity.copy());
            var security=entity.getCompound("Security");
            for(String key:List.of("OwnerName","OwnerID")) {
                if (!entity.contains(key) && security.contains(key)) entity.put(key,security.get(key).copy());
            }
            entity.putString("id","ceconomy:currency_network_cable");
        }
        var security=entity.getCompound("Security");
        EconomyOwnerMigration.convert(entity);
        security=entity.getCompound("Security");
        if (!entity.hasUUID("OwnerID") && !security.hasUUID("OwnerID"))
            warnings.add("Economy infrastructure at "+pos(entity)+": owner name preserved but no UUID in source; ownership must be resolved before use");
    }
    private static String pos(CompoundTag e) {return e.getInt("x")+","+e.getInt("y")+","+e.getInt("z");}
}
