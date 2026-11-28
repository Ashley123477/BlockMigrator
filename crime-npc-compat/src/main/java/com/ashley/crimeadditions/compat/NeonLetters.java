package com.ashley.crimeadditions.compat;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.registries.*;

/** Original wall lettering, with persistent colour and safe dyeing of existing Neoncraft glyphs. */
@EventBusSubscriber(modid="crimeadditions")
public final class NeonLetters {
    public static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("crimeadditions");
    public static final DeferredRegister.Items ITEMS=DeferredRegister.createItems("crimeadditions");
    public static final Map<String,DeferredBlock<Letter>> GLYPHS=new LinkedHashMap<>();
    private static final Map<String,String> NATIVE_GLYPHS=new LinkedHashMap<>();
    public static final Set<DyeColor> SOURCE_COLOURS=Set.of(DyeColor.WHITE,DyeColor.RED,DyeColor.BLUE,DyeColor.GREEN,DyeColor.YELLOW,DyeColor.ORANGE,DyeColor.PINK,DyeColor.PURPLE);
    static {
        try(var input=NeonLetters.class.getResourceAsStream("/compat/neon-native-glyphs.json")) {
            if(input==null)throw new IllegalStateException("Missing native Neoncraft glyph inventory");
            var json=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            for(var entry:json.entrySet())NATIVE_GLYPHS.put(entry.getKey(),entry.getValue().getAsString());
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
        for(char c='a';c<='z';c++)add("letter_"+c);
        for(int i=0;i<10;i++)add("number_"+i);
        for(String arrow:List.of("down","left","right","up"))add("arrow_"+arrow);
    }
    private static void add(String glyph) {
        var block=BLOCKS.register("neon_"+glyph,()->new Letter(BlockBehaviour.Properties.of().sound(SoundType.GLASS).strength(1f,10f).lightLevel(s->15).noOcclusion().isRedstoneConductor((s,l,p)->false)));
        GLYPHS.put(glyph,block);ITEMS.register("neon_"+glyph,()->new LetterItem(block.get(),new Item.Properties()));
    }
    public static void register(IEventBus bus){BLOCKS.register(bus);ITEMS.register(bus);}
    public static String glyph(BlockState state) {
        var id=BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if(id.getNamespace().equals("crimeadditions")&&id.getPath().startsWith("neon_")) {
            String glyph=id.getPath().substring(5);return GLYPHS.containsKey(glyph)?glyph:null;
        }
        if(!id.getNamespace().equals("neoncraft"))return null;
        return NATIVE_GLYPHS.get(id.toString());
    }
    public static BlockState dyedState(BlockState state,DyeColor colour) {
        String glyph=glyph(state);if(glyph==null)return state;
        var next=GLYPHS.get(glyph).get().defaultBlockState().setValue(Letter.COLOUR,colour);
        if(state.hasProperty(BlockStateProperties.FACING))next=next.setValue(BlockStateProperties.FACING,state.getValue(BlockStateProperties.FACING));
        if(state.hasProperty(BlockStateProperties.WATERLOGGED))next=next.setValue(BlockStateProperties.WATERLOGGED,state.getValue(BlockStateProperties.WATERLOGGED));
        return next;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void dye(PlayerInteractEvent.RightClickBlock event) {
        if(!(event.getItemStack().getItem() instanceof DyeItem dye)||glyph(event.getLevel().getBlockState(event.getPos()))==null)return;
        boolean allowed=event.getUseBlock()!=TriState.FALSE&&event.getUseItem()!=TriState.FALSE&&event.getEntity().mayBuild()&&!event.getEntity().isSpectator()&&event.getLevel().mayInteract(event.getEntity(),event.getPos());
        event.setCanceled(true);
        if(!allowed){event.setCancellationResult(InteractionResult.FAIL);return;}
        event.setCancellationResult(applyDye(event.getLevel(),event.getPos(),event.getEntity(),event.getHand(),dye.getDyeColor()));
    }
    /** Cancelling the native interaction prevents its lossy default-state replacement. */
    public static InteractionResult applyDye(Level level,BlockPos pos,Player player,InteractionHand hand,DyeColor colour) {
        if(!(player.getItemInHand(hand).getItem() instanceof DyeItem dye)||dye.getDyeColor()!=colour)return InteractionResult.PASS;
        var state=level.getBlockState(pos);var next=dyedState(state,colour);
        if(glyph(state)==null)return InteractionResult.PASS;
        if(!state.equals(next)&&!level.isClientSide) {
            if(!level.setBlock(pos,next,Block.UPDATE_ALL))return InteractionResult.FAIL;
            if(!player.getAbilities().instabuild)player.getItemInHand(hand).shrink(1);
            level.playSound(null,pos,SoundEvents.DYE_USE,SoundSource.BLOCKS,1f,1f);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    public static ItemStack stack(BlockState state) {
        var item=new ItemStack(state.getBlock());item.set(DataComponents.BLOCK_STATE,new BlockItemStateProperties(Map.of("color",state.getValue(Letter.COLOUR).getName())));return item;
    }
    public static final class LetterItem extends BlockItem {
        LetterItem(Block block,Item.Properties properties){super(block,properties);}
        @Override public net.minecraft.network.chat.Component getName(ItemStack stack) {
            var props=stack.get(DataComponents.BLOCK_STATE);String colour=props==null?"white":props.properties().getOrDefault("color","white");
            return net.minecraft.network.chat.Component.translatable("item.crimeadditions.coloured_neon",net.minecraft.network.chat.Component.translatable("color.minecraft."+colour),super.getName(stack));
        }
    }
    public static final class Letter extends Block implements SimpleWaterloggedBlock {
        public static final EnumProperty<DyeColor> COLOUR=EnumProperty.create("color",DyeColor.class);
        public Letter(BlockBehaviour.Properties properties){super(properties);registerDefaultState(defaultBlockState().setValue(BlockStateProperties.FACING,Direction.NORTH).setValue(BlockStateProperties.WATERLOGGED,false).setValue(COLOUR,DyeColor.WHITE));}
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(BlockStateProperties.FACING,BlockStateProperties.WATERLOGGED,COLOUR);}
        @Override public BlockState getStateForPlacement(BlockPlaceContext context){return defaultBlockState().setValue(BlockStateProperties.FACING,context.getNearestLookingDirection().getOpposite()).setValue(BlockStateProperties.WATERLOGGED,context.getLevel().getFluidState(context.getClickedPos()).is(Fluids.WATER));}
        @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){return switch(state.getValue(BlockStateProperties.FACING)) {case NORTH->box(0,0,15.5,16,16,16);case SOUTH->box(0,0,0,16,16,.5);case WEST->box(15.5,0,0,16,16,16);case EAST->box(0,0,0,.5,16,16);case UP->box(0,0,0,16,.5,16);case DOWN->box(0,15.5,0,16,16,16);};}
        @Override protected FluidState getFluidState(BlockState state){return state.getValue(BlockStateProperties.WATERLOGGED)?Fluids.WATER.getSource(false):super.getFluidState(state);}
        @Override protected BlockState updateShape(BlockState state,Direction d,BlockState other,LevelAccessor level,BlockPos pos,BlockPos otherPos){if(state.getValue(BlockStateProperties.WATERLOGGED))level.scheduleTick(pos,Fluids.WATER,Fluids.WATER.getTickDelay(level));return super.updateShape(state,d,other,level,pos,otherPos);}
        @Override protected BlockState rotate(BlockState state,Rotation rotation){return state.setValue(BlockStateProperties.FACING,rotation.rotate(state.getValue(BlockStateProperties.FACING)));}
        @Override protected BlockState mirror(BlockState state,Mirror mirror){return state.rotate(mirror.getRotation(state.getValue(BlockStateProperties.FACING)));}
        @Override public ItemStack getCloneItemStack(BlockState state,net.minecraft.world.phys.HitResult hit,LevelReader level,BlockPos pos,Player player){return stack(state);}
        @Override protected boolean propagatesSkylightDown(BlockState state,BlockGetter level,BlockPos pos){return state.getFluidState().isEmpty();}
        @Override protected int getLightBlock(BlockState state,BlockGetter level,BlockPos pos){return 0;}
    }
}
