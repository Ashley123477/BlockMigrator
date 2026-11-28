package com.ashley.blockmigrator.audit;

import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.fml.loading.FMLPaths;

/** Opt-in audit source set only. Exits after registry capture, BEFORE server/world creation. */
@EventBusSubscriber(modid="blockmigrator",bus=EventBusSubscriber.Bus.MOD)
public final class PropertyRegistryCapture {
    @SubscribeEvent
    public static void complete(FMLLoadCompleteEvent event) {
        event.enqueueWork(()->{
            try {
                Path game=FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
                if(!java.util.Set.of("run-property-registry-audit", "run-retained-config-audit").contains(game.getFileName().toString()))
                    throw new IllegalStateException("Registry capture requires its dedicated isolated game directory");
                if (System.getProperty("template.audit.root") != null) {
                    TemplatePreviewCapture.run(game);
                    System.exit(0);
                }
                if (System.getProperty("config.audit.output") != null) {
                    RetainedConfigCapture.capture(game);
                    System.exit(0);
                }
                Path output=Path.of(System.getProperty("property.audit.output")).toAbsolutePath().normalize();
                var blocks=new TreeMap<String,Object>();
                for(var block:BuiltInRegistries.BLOCK) {
                    var properties=new TreeMap<String,Object>();
                    var defaults=new TreeMap<String,String>();
                    for(var property:block.getStateDefinition().getProperties()) {
                        var values=new ArrayList<String>();
                        for(var value:property.getPossibleValues())values.add(name(property,value));
                        properties.put(property.getName(),values);
                        defaults.put(property.getName(),name(property,block.defaultBlockState().getValue(property)));
                    }
                    blocks.put(BuiltInRegistries.BLOCK.getKey(block).toString(),Map.of(
                            "class",block.getClass().getName(),"properties",properties,"defaults",defaults));
                }
                var mods=new TreeMap<String,String>();
                for(var mod:ModList.get().getMods())mods.put(mod.getModId(),mod.getVersion().toString());
                var result=new LinkedHashMap<String,Object>();
                result.put("scope","Actual target StateDefinitions; captured at FMLLoadComplete before server/world creation");
                result.put("blocks",blocks);result.put("mods",mods);
                var validations=new ArrayList<Object>();
                var packDirectory=game.getParent().resolve("src/main/resources/migrations");
                try(var paths=Files.list(packDirectory)) {
                    for(var path:paths.filter(p->p.toString().endsWith(".json")).sorted().toList()) {
                        var parsed=com.ashley.blockmigrator.migration.pack.MigrationPackSchema.parse(path.toString(),Files.readString(path));
                        if(parsed.isError())throw new IllegalStateException(parsed.error().toString());
                        var checked=com.ashley.blockmigrator.migration.compile.MigrationValidator.validate(parsed.pack(),mods.keySet());
                        validations.add(checked);
                    }
                }
                result.put("packValidation",validations);
                Files.createDirectories(output.getParent());
                Files.writeString(output,new GsonBuilder().setPrettyPrinting().create().toJson(result));
                System.out.println("PROPERTY_REGISTRY_CAPTURE_COMPLETE blocks="+blocks.size()+" output="+output);
                System.exit(0);
            } catch(Exception failure) {
                throw new IllegalStateException("Registry-only audit failed; world startup must not continue",failure);
            }
        });
    }
    @SuppressWarnings({"unchecked","rawtypes"})
    private static String name(Property property,Object value){return property.getName((Comparable)value);}
}
