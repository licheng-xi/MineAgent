package local.mineagent;

import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import local.mineagent.Route.Cell;

/** A freestanding furnace next to a known, visible crafting station.
 * One operation consumes one ingredient and at most one plank. */
final class Kiln {
    private final Drive d;
    private BlockPos site,pending;
    private int wait,tries,phase,before;
    private boolean expect,fueled;
    private FurnaceScreen owned;
    String task="locate";
    Kiln(Drive drive){d=drive;}
    Cell location(){return site==null?null:new Cell(site.getX(),site.getY(),site.getZ());}
    boolean owns(Minecraft m){
        return m.gui.screen() instanceof FurnaceScreen && (m.gui.screen()==owned || expect);
    }
    void close(Minecraft m) {
        if(owns(m) && m.player!=null && m.player.containerMenu.getCarried().isEmpty())m.gui.screen().onClose();
        expect=fueled=false;owned=null;phase=wait=tries=0;pending=null;task="locate";
    }
    private BlockPos choose(Minecraft m,Camp camp) {
        var t=new Terrain(m.level);
        var player=d.feet();
        var table=camp.tableSpot();
        double best=Double.POSITIVE_INFINITY;BlockPos candidate=null;
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++){
            var b=table.offset(dx,0,dz);
            var c=new Cell(b.getX(),b.getY(),b.getZ());
            if(!t.stand(c) || !m.level.getBlockState(b).isAir() ||
                player.distance(c)<1 || c.distance(d.p.getX(),d.p.getZ())<1.16 ||
                camp.site.distance(c)<1.9 || c.x()==camp.site.x() && c.z()<camp.site.z() ||
                !d.p.isWithinBlockInteractionRange(b.below(),0))continue;
            var surface=m.level.getBlockState(b.below());
            if(!Terrain.soil(surface) && !surface.is(Blocks.STONE))continue;
            var v=Vec3.atCenterOf(b.below()).add(0,.49,0);
            if(!Timber.hit(Timber.see(m,d.p.getEyePosition(),v),b.below()))continue;
            double score=Math.hypot(dx,dz)+.26*c.distance(d.p.getX(),d.p.getZ());
            if(score<best){candidate=b;best=score;}
        }
        return candidate;
    }
    String place(Minecraft m,Camp camp) {
        if(wait-->0)return null;
        if(site!=null && m.level.getBlockState(site).is(Blocks.FURNACE))return "kiln_ready";
        if(pending!=null && m.level.getBlockState(pending).is(Blocks.FURNACE)) {
            site=pending;return "kiln_ready";
        }
        if(!m.level.getBlockState(camp.tableSpot()).is(Blocks.CRAFTING_TABLE))return "table_missing";
        if(pending==null)pending=choose(m,camp);
        if(pending==null)return "no_kiln_site";
        if(!m.level.getBlockState(pending).isAir())return "site_changed";
        int slot=Recipes.readySlot(m,s->s.is(Items.FURNACE));
        if(slot==-2){wait=4;return null;}
        if(slot<0)return "need_furnace";
        if(d.p.getInventory().getSelectedSlot()!=slot){
            d.p.getInventory().setSelectedSlot(slot);wait=3;return null;
        }
        task="place";
        if(!camp.point(m,pending.below(),Direction.UP))return null;
        if(++tries>2)return "placement_failed";
        camp.click(m);wait=6;return null;
    }
    boolean link(Minecraft m,Cell cell){
        var b=Terrain.pos(cell);
        if(!m.level.getBlockState(b).is(Blocks.FURNACE) || !d.p.isWithinBlockInteractionRange(b,0) ||
           !Timber.hit(Timber.see(m,d.p.getEyePosition(),Vec3.atCenterOf(b)),b))return false;
        site=b;return true;
    }
    static boolean putOne(Minecraft m,FurnaceMenu menu,int target,Predicate<ItemStack> match) {
        if(menu.getSlot(target).hasItem() || !menu.getCarried().isEmpty())return false;
        for(int i=3;i<39;i++){
            var stack=menu.getSlot(i).getItem();
            if(stack.isEmpty() || !match.test(stack))continue;
            Recipes.click(m,i,0,ContainerInput.PICKUP);
            if(!match.test(menu.getCarried()))return false;
            Recipes.click(m,target,1,ContainerInput.PICKUP);
            if(!menu.getCarried().isEmpty())Recipes.click(m,i,0,ContainerInput.PICKUP);
            return menu.getCarried().isEmpty() && match.test(menu.getSlot(target).getItem());
        }
        return false;
    }
    String cook(Minecraft m,Camp camp,String skill) {
        boolean charcoal=skill.equals("charcoal");
        Predicate<ItemStack> input=charcoal?s->s.is(ItemTags.LOGS):s->s.is(Items.RAW_IRON);
        var result=charcoal?Items.CHARCOAL:Items.IRON_INGOT;
        if(wait-->0)return null;
        if(site==null || !m.level.getBlockState(site).is(Blocks.FURNACE))return "need_kiln";
        if(!d.p.isWithinBlockInteractionRange(site,0))return "come_closer";
        if(!owns(m)) {
            if(owned!=null)return "screen_changed";
            if(Recipes.empty(m)<1)return "bag_full";
            if(!Timber.hit(Timber.see(m,d.p.getEyePosition(),Vec3.atCenterOf(site)),site))return "kiln_occluded";
            task="open";
            if(!camp.point(m,site,Direction.UP))return null;
            if(++tries>2)return "kiln_busy";
            expect=true;camp.click(m);wait=6;return null;
        }
        if(!(d.p.containerMenu instanceof FurnaceMenu c) || !c.getCarried().isEmpty())return "cursor_busy";
        if(owned==null){owned=(FurnaceScreen)m.gui.screen();expect=false;before=Workshop.count(m,result);}
        if(phase==2)return Workshop.count(m,result)>before?"smelted":"inventory_mismatch";
        if(c.getSlot(2).hasItem()) {
            if(!c.getSlot(2).getItem().is(result))return "kiln_occupied";
            Recipes.click(m,2,0,ContainerInput.QUICK_MOVE);
            task="collect";phase=2;wait=6;return null;
        }
        if(phase==0){
            task="load";
            if(c.getSlot(0).hasItem() && !input.test(c.getSlot(0).getItem()))return "kiln_occupied";
            if(!c.getSlot(0).hasItem() && Recipes.amount(m,input)<1)return "missing_material";
            if(c.getSlot(1).hasItem())return "kiln_occupied";
            if(!c.isLit() && Recipes.boards(m)<1)return "need_plank";
            if(!c.getSlot(0).hasItem() && !putOne(m,c,0,input))return "load_failed";
            fueled=!c.isLit();
            if(fueled && !putOne(m,c,1,s->s.is(ItemTags.PLANKS)))return "fuel_failed";
            phase=1;wait=10;return null;
        }
        task="smelt";
        if(!c.isLit() && !c.getSlot(1).hasItem() && c.getSlot(0).hasItem()){
            if(fueled)return "fuel_failed";
            fueled=true;
            if(Recipes.boards(m)<1 || !putOne(m,c,1,s->s.is(ItemTags.PLANKS)))return "need_plank";
            wait=12;
        }
        return null;
    }
}
