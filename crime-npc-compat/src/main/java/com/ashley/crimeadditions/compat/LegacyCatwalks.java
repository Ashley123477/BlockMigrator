package com.ashley.crimeadditions.compat;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.*;

/** Own geometry for saved Create Deco 1.x catwalks. Textures come from installed Create Deco. */
public final class LegacyCatwalks {
    public static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("crimeadditions");
    public static final DeferredRegister.Items ITEMS=DeferredRegister.createItems("crimeadditions");
    public static final Map<String,DeferredBlock<Catwalk>> MATERIALS=new LinkedHashMap<>();
    static {
        for(String material:List.of("andesite","industrial_iron","iron","zinc","brass","copper")) {
            String name="legacy_"+material+"_catwalk";
            var block=BLOCKS.register(name,()->new Catwalk(BlockBehaviour.Properties.of().strength(2f).sound(SoundType.METAL).noOcclusion()));
            MATERIALS.put(material,block);
            ITEMS.registerSimpleBlockItem(name,block);
        }
    }
    public static void register(IEventBus bus){BLOCKS.register(bus);ITEMS.register(bus);}

    public static final class Catwalk extends Block implements SimpleWaterloggedBlock {
        public static final BooleanProperty BOTTOM=BlockStateProperties.BOTTOM;
        public static final BooleanProperty NORTH=BlockStateProperties.NORTH,EAST=BlockStateProperties.EAST,SOUTH=BlockStateProperties.SOUTH,WEST=BlockStateProperties.WEST;
        private static final BooleanProperty WATER=BlockStateProperties.WATERLOGGED;
        private final VoxelShape[] shapes=new VoxelShape[32];
        public Catwalk(BlockBehaviour.Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(BOTTOM,true).setValue(NORTH,false).setValue(EAST,false).setValue(SOUTH,false).setValue(WEST,false).setValue(WATER,false));
            for(int i=0;i<32;i++) {
                double base=(i&16)!=0?0:-2;
                VoxelShape shape=box(0,base,0,16,base+2,16);
                // Rail bars and posts follow the original bounding coordinates.
                double railBase=base+2;
                if((i&1)!=0)shape=Shapes.or(shape,rail(Direction.NORTH,railBase));
                if((i&2)!=0)shape=Shapes.or(shape,rail(Direction.EAST,railBase));
                if((i&4)!=0)shape=Shapes.or(shape,rail(Direction.SOUTH,railBase));
                if((i&8)!=0)shape=Shapes.or(shape,rail(Direction.WEST,railBase));
                shapes[i]=shape.optimize();
            }
        }
        private static VoxelShape rail(Direction d,double y) {
            if(d==Direction.WEST||d==Direction.EAST){double x=d==Direction.WEST?0:14;return Shapes.or(box(x,y+12,0,x+2,y+14,16),box(x,y,3,x+2,y+12,5),box(x,y,11,x+2,y+12,13));}
            double z=d==Direction.NORTH?0:14;return Shapes.or(box(0,y+12,z,16,y+14,z+2),box(3,y,z,5,y+12,z+2),box(11,y,z,13,y+12,z+2));
        }
        private int index(BlockState s){return (s.getValue(BOTTOM)?16:0)|(s.getValue(NORTH)?1:0)|(s.getValue(EAST)?2:0)|(s.getValue(SOUTH)?4:0)|(s.getValue(WEST)?8:0);}
        @Override protected VoxelShape getShape(BlockState s,BlockGetter l,BlockPos p,CollisionContext c){return shapes[index(s)];}
        @Override protected VoxelShape getCollisionShape(BlockState s,BlockGetter l,BlockPos p,CollisionContext c){return shapes[index(s)];}
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(BOTTOM,NORTH,EAST,SOUTH,WEST,WATER);}
        @Override public BlockState getStateForPlacement(BlockPlaceContext c){return defaultBlockState().setValue(BOTTOM,c.getClickedFace()!=Direction.DOWN).setValue(WATER,c.getLevel().getFluidState(c.getClickedPos()).is(Fluids.WATER));}
        @Override protected FluidState getFluidState(BlockState s){return s.getValue(WATER)?Fluids.WATER.getSource(false):super.getFluidState(s);}
        @Override protected BlockState updateShape(BlockState s,Direction d,BlockState other,LevelAccessor l,BlockPos p,BlockPos q){if(s.getValue(WATER))l.scheduleTick(p,Fluids.WATER,Fluids.WATER.getTickDelay(l));return s;}
        @Override protected BlockState rotate(BlockState s,Rotation r){return remap(s,r::rotate);}
        @Override protected BlockState mirror(BlockState s,Mirror m){return remap(s,m::mirror);}
        private BlockState remap(BlockState s,java.util.function.UnaryOperator<Direction> f){var result=s;for(Direction d:Direction.Plane.HORIZONTAL)result=result.setValue(property(f.apply(d)),s.getValue(property(d)));return result;}
        private static BooleanProperty property(Direction d){return switch(d){case NORTH->NORTH;case EAST->EAST;case SOUTH->SOUTH;case WEST->WEST;default->throw new IllegalArgumentException();};}
    }
}
