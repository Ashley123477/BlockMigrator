package com.ashley.crimeadditions.compat.mixin;

import com.ashley.crimeadditions.compat.FlashNpcCompatibility;
import com.ashley.crimeadditions.compat.FlashNpcEditorData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Native overrides that cannot be expressed in a CustomNPCs saved record. */
@Pseudo
@Mixin(targets="noppes.npcs.entity.EntityNPCInterface",remap=false)
public abstract class FlashNpcEntityMixin extends PathfinderMob {
    private static final String FLASH_GEOMETRY="crimeadditions:flashnpc_geometry";
    protected FlashNpcEntityMixin(EntityType<? extends PathfinderMob> type,Level level){super(type,level);}
    private boolean flashMarked(){return getPersistentData().contains(FlashNpcCompatibility.MARKER);}
    private boolean legacy(String key){return flashMarked()&&FlashNpcEditorData.flag(getPersistentData().getCompound(FlashNpcCompatibility.MARKER),key);}
    @Inject(method="getDimensions",at=@At("HEAD"),cancellable=true)
    private void flashDimensions(Pose pose,CallbackInfoReturnable<EntityDimensions> result) {
        if(!flashMarked()&&!getPersistentData().contains(FLASH_GEOMETRY))return;
        var source=flashMarked()?FlashNpcCompatibility.Native.geometry(getPersistentData().getCompound(FlashNpcCompatibility.MARKER)):getPersistentData().getCompound(FLASH_GEOMETRY);
        if(source.getBoolean("nativePose"))return;
        float height=source.getBoolean("crouching")?1.5f:source.getBoolean("sitting")?1.3f:1.8f;
        result.setReturnValue(EntityDimensions.scalable(0.6f,height));
    }
    @Override public SoundSource getSoundSource(){return legacy("legacySounds")?SoundSource.PLAYERS:super.getSoundSource();}
    @Override public LivingEntity.Fallsounds getFallSounds(){return legacy("legacySounds")?new LivingEntity.Fallsounds(SoundEvents.PLAYER_SMALL_FALL,SoundEvents.PLAYER_BIG_FALL):super.getFallSounds();}
    @Inject(method="hurt",at=@At("HEAD"),cancellable=true)
    private void flashDamage(DamageSource source,float amount,CallbackInfoReturnable<Boolean> result) {
        if(!legacy("legacyDamage"))return;
        // Native faction friendliness, resistances and suffocation immunity are absent
        // in the source ambient creature. Restore vanilla damage for this opt-in data.
        result.setReturnValue(source.is(DamageTypes.PLAYER_ATTACK)&&!legacy("playerDamage")?false:super.hurt(source,amount));
    }
    @Inject(method="playHurtSound",at=@At("HEAD"),cancellable=true)
    private void flashHurt(DamageSource source,CallbackInfo callback) {
        if(!legacy("legacySounds"))return;
        SoundEvent sound=source.is(DamageTypeTags.IS_FIRE)?SoundEvents.PLAYER_HURT_ON_FIRE:source.is(DamageTypes.DROWN)?SoundEvents.PLAYER_HURT_DROWN:source.is(DamageTypes.SWEET_BERRY_BUSH)?SoundEvents.PLAYER_HURT_SWEET_BERRY_BUSH:SoundEvents.PLAYER_HURT;
        playSound(sound,getSoundVolume(),getVoicePitch());callback.cancel();
    }
    @Inject(method="dropCustomDeathLoot",at=@At("HEAD"),cancellable=true)
    private void flashEquipmentDrops(ServerLevel level,DamageSource source,boolean recentlyHit,CallbackInfo callback) {
        if(!legacy("legacyDrops"))return;
        // Restore the engine's equipment drop rules, including enchantments and damage.
        super.dropCustomDeathLoot(level,source,recentlyHit);callback.cancel();
    }
    @Redirect(method="die",at=@At(value="INVOKE",target="Lnoppes/npcs/entity/data/DataAdvanced;playSound(IFF)V"))
    private void flashDeathSound(noppes.npcs.entity.data.DataAdvanced advanced,int kind,float volume,float pitch) {
        if(legacy("legacySounds"))playSound(SoundEvents.PLAYER_DEATH,volume,pitch);
        else advanced.playSound(kind,volume,pitch);
    }
    @Redirect(method="travel",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/ai/attributes/AttributeInstance;setBaseValue(D)V"))
    private void flashStepHeight(net.minecraft.world.entity.ai.attributes.AttributeInstance attribute,double value) {
        attribute.setBaseValue(legacy("legacyAI")?FlashNpcEditorData.settings(getPersistentData().getCompound(FlashNpcCompatibility.MARKER)).getDouble("stepHeight"):value);
    }
    @Inject(method="writeSpawnData()Lnet/minecraft/nbt/CompoundTag;",at=@At("RETURN"))
    private void flashWriteGeometry(CallbackInfoReturnable<net.minecraft.nbt.CompoundTag> result) {
        if(!flashMarked())return;
        var geometry=FlashNpcCompatibility.Native.geometry(getPersistentData().getCompound(FlashNpcCompatibility.MARKER));
        result.getReturnValue().put(FLASH_GEOMETRY,geometry);
    }
    @Inject(method="readSpawnData(Lnet/minecraft/nbt/CompoundTag;)V",at=@At("TAIL"))
    private void flashReadGeometry(net.minecraft.nbt.CompoundTag tag,CallbackInfo callback) {
        if(!level().isClientSide||!tag.contains(FLASH_GEOMETRY))return;
        getPersistentData().put(FLASH_GEOMETRY,tag.getCompound(FLASH_GEOMETRY).copy());refreshDimensions();
    }
}
