package local.mineagent;

import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;

final class Recipes {
    enum Recipe {
        BOARDS(new int[]{1},1),BENCH(new int[]{1,2,3,4},4),STICKS(new int[]{1,3},2),PICK(new int[]{1,2,3,5,8},3),
        HOE(new int[]{1,2,5,8},2),BREAD(new int[]{1,2,3},3),
        TORCH(new int[]{1,3},1),IRON_PICK(new int[]{1,2,3,5,8},3),
        STONE_PICK(new int[]{1,2,3,5,8},3),FURNACE(new int[]{1,2,3,4,6,7,8,9},8);
        boolean workbench(){return this==HOE || this==BREAD || this==PICK || this==IRON_PICK || this==STONE_PICK || this==FURNACE;}
        final int[] slots;
        final int primary;
        Recipe(int[] slots,int primary){this.slots=slots;this.primary=primary;}
        boolean result(ItemStack item) {
            return switch(this) {
                case BOARDS->item.is(ItemTags.PLANKS);
                case BENCH->item.is(Items.CRAFTING_TABLE);
                case STICKS->item.is(Items.STICK);
                case PICK->item.is(Items.WOODEN_PICKAXE);
                case HOE->item.is(Items.WOODEN_HOE);
                case BREAD->item.is(Items.BREAD);
                case TORCH->item.is(Items.TORCH);
                case IRON_PICK->item.is(Items.IRON_PICKAXE);
                case STONE_PICK->item.is(Items.STONE_PICKAXE);
                case FURNACE->item.is(Items.FURNACE);
            };
        }
    }
    private Screen own;
    private int delay,age;
    private boolean placed,collected;
    private Recipe current;
    private int before;
    private boolean expectTable;
    static int amount(Minecraft m,Predicate<ItemStack> accept) {
        int n=0;
        for(int i=0;i<36;i++){
            var s=m.player.getInventory().getItem(i);
            if(!s.isEmpty() && accept.test(s))n+=s.getCount();
        }
        return n;
    }
    static int boards(Minecraft m){return amount(m,s->s.is(ItemTags.PLANKS));}
    static int empty(Minecraft m) {
        int n=0;
        for(int i=0;i<36;i++)if(m.player.getInventory().getItem(i).isEmpty())n++;
        return n;
    }
    static int bar(Minecraft m,Predicate<ItemStack> accept) {
        for(int i=0;i<9;i++) {
            var item=m.player.getInventory().getItem(i);
            if(!item.isEmpty()&&accept.test(item))return i;
        }
        return -1;
    }
    // Move one existing stack into view using the same swap action as a number key.
    // No slot changes are made to a foreign container. Recheck on the next tick.
    static int readySlot(Minecraft m,Predicate<ItemStack> accept) {
        int slot=bar(m,accept);
        if(slot>=0)return slot;
        var p=m.player;var c=p.inventoryMenu;
        if(m.gui.screen()!=null || p.containerMenu!=c || !c.getCarried().isEmpty())return -1;
        int dest=8;
        for(int i=0;i<9;i++)if(p.getInventory().getItem(i).isEmpty()){dest=i;break;}
        for(int i=9;i<36;i++){
            var s=c.getSlot(i).getItem();
            if(s.isEmpty() || !accept.test(s))continue;
            click(m,i,dest,ContainerInput.SWAP);return -2;
        }
        return -1;
    }
    boolean owns(Minecraft m) {
        return (own!=null && m.gui.screen()==own) || (expectTable && m.gui.screen() instanceof CraftingScreen);
    }
    void expect(){expectTable=true;}
    void close(Minecraft m) {
        if(owns(m) && m.player!=null && m.player.containerMenu.getCarried().isEmpty())m.gui.screen().onClose();
        own=null;expectTable=false;
        placed=collected=false;delay=age=0;current=null;
    }
    static void click(Minecraft m,int slot,int button,ContainerInput action) {
        m.gameMode.handleContainerInput(m.player.containerMenu.containerId,slot,button,action,m.player);
    }
    private static boolean fill(Minecraft m,Predicate<ItemStack> test,int[] slots,int begin,int end) {
        var c=m.player.containerMenu;
        int from=c instanceof CraftingMenu?10:9;
        int idx=begin;
        for(int i=from;i<from+36 && idx<end;i++) {
            var stack=c.getSlot(i).getItem();
            if(stack.isEmpty()||!test.test(stack))continue;
            click(m,i,0,ContainerInput.PICKUP);
            if(c.getCarried().isEmpty())return false;
            while(idx<end && !c.getCarried().isEmpty()) {
                int dest=slots[idx++];
                if(c.getSlot(dest).hasItem())break;
                click(m,dest,1,ContainerInput.PICKUP);
                if(c.getSlot(dest).getItem().getCount()!=1)break;
            }
            if(!c.getCarried().isEmpty())click(m,i,0,ContainerInput.PICKUP);
            if(!c.getCarried().isEmpty())return false;
        }
        if(idx<end)return false;
        for(int j=begin;j<end;j++)if(!test.test(c.getSlot(slots[j]).getItem()))return false;
        return true;
    }
    String tick(Minecraft m, Recipe requested) {
        if(++age>100)return "recipe_timeout";
        if(current==null) {
            if(empty(m)<2)return "bag_full";
            if(requested.workbench()) {
                if(!(m.gui.screen() instanceof CraftingScreen) || !expectTable)return null;
                own=m.gui.screen();expectTable=false;
            } else {
                if(m.gui.screen()!=null || m.player.containerMenu!=m.player.inventoryMenu)return "screen_changed";
                own=new InventoryScreen(m.player);
                m.gui.setScreen(own);
            }
            current=requested;before=amount(m,current::result);
            delay=4;return null;
        }
        if(!owns(m) || requested!=current)return "screen_changed";
        if(delay-->0)return null;
        var c=m.player.containerMenu;
        if(!c.getCarried().isEmpty())return "cursor_busy";
        if(collected) {
            if(amount(m,current::result)<=before)return "inventory_mismatch";
            close(m);return "done";
        }
        if(!placed) {
            int n=current.workbench()?10:5;
            for(int i=0;i<n;i++)if(c.getSlot(i).hasItem())return "grid_busy";
            Predicate<ItemStack> primary=current==Recipe.BOARDS?s->s.is(ItemTags.LOGS):s->s.is(ItemTags.PLANKS);
            if(current==Recipe.STONE_PICK || current==Recipe.FURNACE)primary=s->s.is(Items.COBBLESTONE);
            if(current==Recipe.BREAD)primary=s->s.is(Items.WHEAT);
            if(current==Recipe.IRON_PICK)primary=s->s.is(Items.IRON_INGOT);
            if(current==Recipe.TORCH)primary=s->s.is(Items.CHARCOAL)||s.is(Items.COAL);
            boolean sticks=current==Recipe.HOE || current==Recipe.PICK || current==Recipe.STONE_PICK || current==Recipe.IRON_PICK;
            if(current==Recipe.TORCH && Workshop.count(m,Items.STICK)<1)return "missing_material";
            if(amount(m,primary)<current.primary || (sticks && Workshop.count(m,Items.STICK)<2))return "missing_material";
            if(!fill(m,primary,current.slots,0,current.primary))return "fill_failed";
            if(sticks && !fill(m,s->s.is(Items.STICK),current.slots,current.primary,current.slots.length))return "fill_failed";
            if(current==Recipe.TORCH && !fill(m,s->s.is(Items.STICK),current.slots,1,2))return "fill_failed";
            placed=true;delay=3;return null;
        }
        var result=c.getSlot(0).getItem();
        if(result.isEmpty())return null;
        if(!current.result(result))return "unexpected_recipe";
        click(m,0,0,ContainerInput.QUICK_MOVE);collected=true;delay=5;return null;
    }
}
