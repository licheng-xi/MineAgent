package local.mineagent;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.*;
import net.minecraft.tags.ItemTags;

final class Workshop {
    private final Recipes recipes=new Recipes();
    private Recipes.Recipe goal;
    private int delay;
    boolean owns(Minecraft m){return recipes.owns(m);}
    static int count(Minecraft m,Item item){return m.player.getInventory().countItem(item);}
    static int logs(Minecraft m){return Recipes.amount(m,s->s.is(ItemTags.LOGS));}
    void close(Minecraft m){recipes.close(m);}
    String update(Minecraft m) {
        if(delay-->0)return null;
        if(goal==null)goal=Recipes.boards(m)<4?Recipes.Recipe.BOARDS:Recipes.Recipe.BENCH;
        String result=recipes.tick(m,goal);
        if(!"done".equals(result))return result;
        if(goal==Recipes.Recipe.BENCH)return "workbench";
        goal=null;delay=4;
        return null;
    }
}
