package local.mineagent;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import local.mineagent.Route.Cell;

/** Keep only first visible surfaces and recent markers. Never read a save or a world seed. */
final class Sight {
    record Marker(String type,int x,int y,int z,int tick) {
        Cell cell(){return new Cell(x,y,z);}
    }
    final Map<String,Marker> marks=new LinkedHashMap<>();
    List<Integer> open=List.of();
    private int offset;
    private void note(String type,BlockPos p,int tick) {
        String key=type+"@"+(p.getX()>>3)+","+(p.getZ()>>3);
        marks.put(key,new Marker(type,p.getX(),p.getY(),p.getZ(),tick));
        if(marks.size()>80)marks.remove(marks.keySet().iterator().next());
    }
    List<Marker> closest(Drive d,int n) {
        return marks.values().stream().sorted(Comparator.comparingDouble(m->m.cell().distance(d.feet())+switch(m.type){
            case "lava","iron","coal","melon","drop/minecraft:apple"->-18;
            case "canopy"->6;
            default->0;
        })).limit(n).toList();
    }
    void scan(Minecraft m,Drive d,int tick,boolean detailed) {
        var eye=d.p.getEyePosition();
        marks.values().removeIf(mark->tick-mark.tick>2200);
        for(int dx=-32;dx<=32;dx+=detailed?4:8)for(int pitch:new int[]{-14,-5,2,6,10,14,23,42}) {
            var dir=Vec3.directionFromRotation(pitch,d.p.getYRot()+dx+offset);
            var h=m.level.clip(new ClipContext(eye,eye.add(dir.scale(30)),ClipContext.Block.COLLIDER,
                              ClipContext.Fluid.SOURCE_ONLY,d.p));
            if(h.getType()!=HitResult.Type.BLOCK)continue;
            var p=h.getBlockPos();var s=m.level.getBlockState(p);
            String type= s.is(BlockTags.OVERWORLD_NATURAL_LOGS)?"tree":
                     s.is(BlockTags.LEAVES)?"canopy":s.is(Blocks.STONE)?"stone":
                     s.is(Blocks.WATER)?"water":s.is(Blocks.LAVA)?"lava":
                     s.is(Blocks.CRAFTING_TABLE)?"table":s.is(Blocks.FURNACE)?"furnace":
                     s.is(Blocks.COAL_ORE)?"coal":s.is(Blocks.IRON_ORE)?"iron":
                     s.is(Blocks.MELON)?"melon":s.is(Blocks.HAY_BLOCK)?"hay":
                     s.is(Blocks.SAND)?"sand":null;
            if(type!=null)note(type,p,tick);
        }
        offset=(offset+1)%4;
        for(var e:m.level.entitiesForRendering()){
            if(e instanceof ItemEntity i && d.p.distanceToSqr(e)<144 && d.p.hasLineOfSight(e))
                note("drop/"+BuiltInRegistries.ITEM.getKey(i.getItem().getItem()),e.blockPosition(),tick);
        }
        if(!d.p.onGround())return;
        var map=new Terrain(m.level);
        ArrayList<Integer> distances=new ArrayList<>();
        for(int i=0;i<8;i++) {
            double a=i*Math.PI/4;
            Cell prev=d.feet();int free=0;
            for(int k=1;k<=10;k++) {
                Cell c=map.support(Cell.at(d.p.getX()-Math.sin(a)*k,prev.y(),d.p.getZ()+Math.cos(a)*k));
                if(c==null || (!c.equals(prev) && !map.step(prev,c)))break;
                free=k;prev=c;
            }
            distances.add(free);
        }
        open=List.copyOf(distances);
    }
}
