package local.mineagent;

import java.util.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import local.mineagent.Route.Cell;

final class Terrain implements Route.Map3 {
    final ClientLevel world;
    private final Map<Cell,Byte> sample=new HashMap<>();
    static final byte VOID=-1, OBSTACLE=0, AIR=1, FLOOR=2;
    Terrain(ClientLevel world) {this.world=world;}
    static BlockPos pos(Cell c){return new BlockPos(c.x(),c.y(),c.z());}
    static boolean soil(BlockState s){
        return s.is(Blocks.GRASS_BLOCK) || s.is(BlockTags.DIRT) || s.is(Blocks.PODZOL) ||
               s.is(Blocks.MYCELIUM) || s.is(Blocks.MOSS_BLOCK);
    }
    byte read(Cell c) {
        Byte saved=sample.get(c);
        if(saved!=null) return saved;
        byte value=inspect(c);
        sample.put(c,value);return value;
    }
    byte inspect(Cell c) {
        BlockPos p=pos(c);
        if(world.getChunkSource().getChunkNow(c.x()>>4,c.z()>>4)==null || !world.getWorldBorder().isWithinBounds(p)) return VOID;
        BlockState s=world.getBlockState(p);
        if(s.isAir()) return AIR;
        if(!s.getFluidState().isEmpty() || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.FIRE) ||
           s.is(Blocks.SOUL_FIRE) || s.is(Blocks.CACTUS) || s.is(Blocks.CAMPFIRE) ||
           s.is(Blocks.SOUL_CAMPFIRE) || s.is(Blocks.SWEET_BERRY_BUSH) ||
           s.is(Blocks.POWDER_SNOW) || s.is(Blocks.WITHER_ROSE) || s.is(Blocks.POINTED_DRIPSTONE) ||
           s.is(Blocks.LAVA) || s.is(Blocks.NETHER_PORTAL) || s.is(Blocks.END_PORTAL)) return VOID;
        if(s.isCollisionShapeFullBlock(world,p)) return FLOOR;
        if((s.is(Blocks.SHORT_GRASS) || s.is(Blocks.TALL_GRASS) || s.is(Blocks.FERN) ||
            s.is(Blocks.LARGE_FERN) || s.is(Blocks.SHORT_DRY_GRASS) || s.is(Blocks.TALL_DRY_GRASS) ||
            s.is(Blocks.LEAF_LITTER) || s.is(Blocks.BUSH) || s.is(Blocks.DEAD_BUSH) ||
            s.is(Blocks.PINK_PETALS) || s.is(Blocks.WILDFLOWERS) || s.is(BlockTags.FLOWERS) ||
            s.is(Blocks.BROWN_MUSHROOM) || s.is(Blocks.RED_MUSHROOM) ||
            s.is(Blocks.TORCH)) && s.getCollisionShape(world,p).isEmpty()) return AIR;
        return OBSTACLE;
    }
    public boolean clear(Cell c) {return read(c)==AIR;}
    public boolean stand(Cell c) {
        return read(c.offset(0,-1,0))==FLOOR && clear(c) && clear(c.offset(0,1,0));
    }
}
