package local.mineagent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import local.mineagent.Route.Cell;

final class Drive extends Steering {
    final LocalPlayer p;
    boolean walk,sprint,jump,dig,using;
    float lastYaw,lastPitch;
    long frame;
    Drive(LocalPlayer p) {
        this.p=p;
        yaw=lastYaw=p.getYRot();pitch=lastPitch=p.getXRot();
        frame=System.nanoTime();
    }
    Cell feet() { return Cell.at(p.getX(),p.getY(),p.getZ()); }
    void aim(double x,double y,double z) {
        var eye=p.getEyePosition();
        double dx=x-eye.x,dz=z-eye.z;
        yaw=Route.yaw(dx,dz);
        pitch=-Math.toDegrees(Math.atan2(y-eye.y,Math.hypot(dx,dz)));
    }
    boolean overridden() {
        return Math.abs(Route.wrap(p.getYRot()-lastYaw))>1.2 || Math.abs(p.getXRot()-lastPitch)>1.2;
    }
    void render(long now) {
        double dt=Math.min(.05,Math.max(0,(now-frame)/1e9));frame=now;
        lastYaw=(float)Route.rotate(p.getYRot(),Route.wrap(yaw-p.getYRot()),dt,235);
        lastPitch=(float)Route.rotate(p.getXRot(),pitch-p.getXRot(),dt,158);
        p.setYRot(lastYaw);p.setXRot(lastPitch);
    }
    void keys(Minecraft m,boolean w,boolean s,boolean j,boolean d) {
        if(w!=walk) {m.options.keyUp.setDown(w);walk=w;}
        if(s!=sprint) {m.options.keySprint.setDown(s);sprint=s;}
        if(j!=jump) {m.options.keyJump.setDown(j);jump=j;if(j)jumpCount++;}
        if(d!=dig) {m.options.keyAttack.setDown(d);dig=d;}
    }
    boolean takeover(Minecraft m) {
        var o=m.options;
        return overridden() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown() ||
            o.keyShift.isDown() || o.keyUse.isDown()!=using || o.keyAttack.isDown()!=dig ||
            o.keyJump.isDown()!=jump || o.keyUp.isDown()!=walk || o.keySprint.isDown()!=sprint;
    }
    void use(Minecraft m,boolean value) {
        if(using!=value){m.options.keyUse.setDown(value);using=value;}
    }
    void idle(Minecraft m) { keys(m,false,false,false,false);use(m,false); }
    Result go(Minecraft m,Cell dest,double stopDistance,boolean run) {
        var v=p.getDeltaMovement();
        var here=new Pose(p.getX(),p.getY(),p.getZ(),p.getYRot(),v.x,v.z,
                           p.onGround(),p.horizontalCollision,p.isSprinting());
        var instruction=advance(new Terrain(m.level),here,dest,stopDistance,
                       run && !m.options.toggleSprint().get() && p.getFoodData().getFoodLevel()>8);
        keys(m,instruction.walk(),instruction.sprint(),instruction.jump(),false);
        return instruction.result();
    }
}
