package local.mineagent.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class RenderHook {
    @Inject(method="renderFrame",at=@At("HEAD"))
    private void moveView(boolean tick, CallbackInfo ci) {
        local.mineagent.MineAgent.render((Minecraft)(Object)this);
    }
}
