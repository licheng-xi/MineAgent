package local.mineagent;

import static local.mineagent.Route.Cell;

/**
 * Short conservative envelope for regular, full-height Overworld terrain.
 * It never moves the player. It can veto or delay a jump and request a replan.
 */
final class Trajectory {
    enum Decision { RUN, HOLD, DETOUR }
    static Decision jump(Route.Map3 land,double x,double z,int floor,double heading,
                         double vx,double vz,boolean sprint,boolean alreadyRunning) {
        double a=Math.toRadians(heading),fx=-Math.sin(a),fz=Math.cos(a);
        double impulse=sprint?.2:0;
        vx+=fx*impulse; vz+=fz*impulse;
        double y=0,vy=.42;
        boolean rose=false;
        for(int k=0;k<15;k++){
            double gain=k==0?(sprint?.1274:.098):(sprint?.02548:.0196);
            vx+=fx*gain;vz+=fz*gain;
            double nx=x+vx,nz=z+vz;
            double next=y+vy;
            if(next<-.01 && !rose)return Decision.DETOUR;
            Cell center=Cell.at(nx,floor,nz);
            int top=-2;
            if(land.stand(center))top=0;
            else if(land.stand(center.offset(0,1,0)))top=1;
            else if(land.stand(center.offset(0,-1,0)))top=-1;
            else if(rose && land.stand(center.offset(0,2,0))) {
                // Upper riser blocks forward motion until a second jump on the first step.
                return Decision.RUN;
            }
            if(top==-2)return Decision.DETOUR;
            if(top>0)rose=true;
            int head=(int)Math.floor(Math.max(next,top)+1.798);
            if(!land.clear(center.offset(0,head,0)))return Decision.DETOUR;
            if(rose && vy<0 && next<=top+.001){
                // One further step of drift and two shoulders must not hang over a drop.
                for(double side:new double[]{-.26,0,.26}) {
                    Cell c=Cell.at(nx+vx*1.4+fz*side,floor+top,nz+vz*1.4-fx*side);
                    if(!land.stand(c) && !land.stand(c.offset(0,1,0)) &&
                       !land.stand(c.offset(0,-1,0)))return Decision.DETOUR;
                }
                return Decision.RUN;
            }
            if(top>next+.001 && vy>0) {
                // A jump initiated flush against a block can slide up its face.
                vx=vz=0;
            } else {x=nx;z=nz;}
            y=next;vy=(vy-.08)*.98;
            double drag=k==0?.546:.91;
            vx*=drag;vz*=drag;
        }
        return (!rose && !alreadyRunning)?Decision.HOLD:Decision.DETOUR;
    }
}
