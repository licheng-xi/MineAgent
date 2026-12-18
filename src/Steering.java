package local.mineagent;

import java.util.*;
import local.mineagent.Route.Cell;

class Steering {
    record Pose(double x,double y,double z,double yaw,double vx,double vz,
                boolean grounded,boolean collision,boolean sprinting){
        Cell feet(){return Cell.at(x,y,z);}
    }
    record Output(Result result,double yaw,double pitch,boolean walk,boolean sprint,boolean jump){}
    private Pose pose;
    private boolean forwardHeld;
    private Output command(Result r,boolean go,boolean dash,boolean hop) {
        forwardHeld=go;
        return new Output(r,yaw,pitch,go,dash,hop);
    }
    private Output stop(Result r) {return command(r,false,false,false);}

    enum Result { MOVING, ARRIVED, NO_ROUTE, STUCK }
    final Route.Watch watch=new Route.Watch();
    final HashSet<Cell> blocked=new HashSet<>();
    private Route.Search planning;
    private Cell goal;
    private List<Cell> path=List.of();
    private int next, age, timeout, recovery, recoverTicks, tries, air;
    private double rescueYaw;
    private int floor,slow;
    private boolean staircase;
    int plans, stuckCount, jumpCount, badPlan, brakes;
    double yaw,pitch;
    void clearRoute() {
        planning=null;path=List.of();next=age=timeout=brakes=0;watch.reset();
        forwardHeld=false;
    }
    void retry(){goal=null;clearRoute();}
    void target(Cell dest) {
        if(!dest.equals(goal)) {
            goal=dest;clearRoute();blocked.clear();recovery=recoverTicks=tries=0;
        }
    }
    private void trim() {
        if(next>=path.size()) return;
        int best=next;
        double near=path.get(next).distance(pose.x,pose.z);
        for(int i=next+1;i<Math.min(next+5,path.size());i++) {
            double d=path.get(i).distance(pose.x,pose.z);
            if(d<near){near=d;best=i;}
        }
        next=best;
        if(near<.69 && next+1<path.size()) next++;
    }
    // Follow a line only when the traversed columns and both shoulders are supported.
    private boolean corridor(Route.Map3 t,Cell to) {
        double x=pose.x,z=pose.z,dx=to.x()+.5-x,dz=to.z()+.5-z,len=Math.hypot(dx,dz);
        if(len<.25) return true;
        double ux=dx/len,uz=dz/len;
        int y=floor;
        for(double s=.22;s<len+.12;s+=.25) {
            double u=x+s*ux,v=z+s*uz;
            Cell center=t.support(Cell.at(u,y,v));
            if(center==null) return false;
            y=center.y();
            if(Math.abs(y-floor)>1) return false;
            for(double side:new double[]{-.415,.415}) {
                Cell c=t.support(Cell.at(u+uz*side,y,v-ux*side));
                if(c==null || c.y()>y || c.y()<y-1) return false;
            }
        }
        return y==to.y();
    }
    // Free space before a full-block rise; -1 marks unsafe terrain.
    private double obstacle(Route.Map3 t,double heading,double max) {
        double a=Math.toRadians(heading),dx=-Math.sin(a),dz=Math.cos(a);
        for(double s=.12;s<max;s+=.1) {
            double x=pose.x+dx*s,z=pose.z+dz*s;
            Cell c=Cell.at(x,floor,z);
            if(t.stand(c)) continue;
            if(t.stand(c.offset(0,1,0)) && t.clear(c.offset(0,3,0))) return s;
            if(t.stand(c.offset(0,-1,0)) && t.clear(c.offset(0,2,0))) continue;
            return s<1.18 ? -1 : Double.POSITIVE_INFINITY;
        }
        return Double.POSITIVE_INFINITY;
    }
    private Output recover(Route.Map3 t) {
        watch.reset();stuckCount++;
        if(++recovery>3){return stop(Result.STUCK);}
        if(next<path.size()) blocked.add(path.get(next));
        clearRoute();
        for(double delta:new double[]{68,-68,105,-105,155}) {
            double test=pose.yaw+(recovery%2==0?-delta:delta);
            double a=Math.toRadians(test);
            Cell candidate=Cell.at(pose.x-1.32*Math.sin(a),floor,pose.z+1.32*Math.cos(a));
            if(!t.stand(candidate) || !corridor(t,candidate) || !Double.isInfinite(obstacle(t,test,1.6))) continue;
            rescueYaw=test;recoverTicks=7;timeout=28;return stop(Result.MOVING);
        }
        return stop(Result.MOVING);
    }
    // A sprint impulse carries momentum beyond the first landing block.
    // Reserve a wider envelope near ledges and during a change of direction.
    private boolean runway(Route.Map3 t) {
        double a=Math.toRadians(pose.yaw),fx=-Math.sin(a),fz=Math.cos(a);
        for(double s=1.45;s<4.95;s+=.38)for(double side:new double[]{-.92,-.46,0,.46,.92}){
            Cell p=Cell.at(pose.x+s*fx+side*fz,floor,pose.z+s*fz-side*fx);
            if(!t.stand(p) && !t.stand(p.offset(0,1,0)))return false;
        }
        return true;
    }
    Output advance(Route.Map3 t,Pose current,Cell dest,double stopDistance,boolean run) {
        pose=current;
        target(dest);
        if(pose.grounded) {floor=pose.feet().y();air=0;} else if(++air>20) {return stop(Result.STUCK);}
        double dist=dest.distance(pose.x,pose.z);
        if(dist<stopDistance && pose.grounded) {clearRoute();return stop(Result.ARRIVED);}
        if(recoverTicks>0) {
            yaw=rescueYaw;pitch=10;
            if(--timeout<0) {return stop(Result.STUCK);}
            boolean straight=Math.abs(Route.wrap(yaw-pose.yaw))<19;
            boolean safe=straight && Double.isInfinite(obstacle(t,pose.yaw,.8));
            if(straight && !safe){recoverTicks=0;timeout=0;return stop(Result.MOVING);}
            if(safe && --recoverTicks==0)timeout=0;
            return command(Result.MOVING,safe,false,false);
        }
        if(forwardHeld && watch.stuck(pose.x,pose.z) && pose.grounded) return recover(t);
        if(!forwardHeld) watch.reset();
        trim();age++;
        if(planning==null && pose.grounded && (next>=path.size() || age>45 ||
           (path.size()-next<5 && path.getLast().distance(dest)>0 && age>6))) {
            planning=new Route.Search(t,pose.feet(),dest,22,blocked);
        }
        if(planning!=null && planning.advance(150,System.nanoTime()+2_500_000L)) {
            var result=planning.path();plans++;planning=null;
            if(result.size()<2) {
                badPlan++;
                if(next>=path.size() || path.getLast().distance(pose.x,pose.z)<.83) {
                    return stop(Result.NO_ROUTE);
                }
            } else {
                path=result;next=1;age=0;trim();
            }
        }
        if(next>=path.size()) {
            if(++tries>32)return stop(Result.NO_ROUTE);
            return stop(Result.MOVING);
        }
        tries=0;
        Cell carrot=path.get(next);
        for(int i=Math.min(path.size()-1,next+4);i>next;i--) {
            Cell b=path.get(i);
            if(b.distance(pose.x,pose.z)<4.45 && corridor(t,b)) {carrot=b;break;}
        }
        // Account for the sideways drift still carried into a corner.
        double dx=carrot.x()+.5-pose.x,dz=carrot.z()+.5-pose.z;
        double len=Math.hypot(dx,dz);
        if(len>.3 && pose.grounded) {
            double drift=(dz*pose.vx-dx*pose.vz)/len;
            dx-=drift*dz/len*1.55;
            dz+=drift*dx/len*1.55;
        }
        yaw=Route.yaw(dx,dz); pitch=9-(carrot.y()-floor)*4.5;
        double diff=Math.abs(Route.wrap(yaw-pose.yaw));
        double ahead=obstacle(t,pose.yaw,1.98);
        boolean aligned=diff<46;
        boolean forward=aligned && ahead>=0;
        if(pose.grounded && ahead>=0 && Double.isFinite(ahead)) {
            double a=Math.toRadians(pose.yaw);
            Cell beyond=Cell.at(pose.x-(ahead+1.15)*Math.sin(a),floor+2,pose.z+(ahead+1.15)*Math.cos(a));
            staircase=t.stand(beyond);
            if(staircase)slow=15;
        }
        if(slow>0)slow--;
        boolean dash=slow==0 && run && forward && diff<29 && dist>2.25;
        double speed=Math.hypot(pose.vx,pose.vz);
        if(pose.grounded && ahead>=0 && Double.isFinite(ahead) && (dash||pose.sprinting) &&
             (diff>14 || !runway(t))) {
            slow=12;dash=false;
            if(pose.sprinting)return stop(Result.MOVING);
        }
        double lead=dash ? 1.92 : staircase?1.48:1.16;
        if(staircase && pose.sprinting && pose.grounded)forward=false;
        if(pose.grounded && ahead<=lead && ahead>=0 && diff>12) {forward=false;dash=false;}
        boolean hop=forward && pose.grounded && ahead<=lead && diff<=12 &&
             (speed>.045 || pose.collision || ahead<.68) &&
             t.clear(pose.feet().offset(0,2,0)) && t.clear(pose.feet().offset(0,3,0));
        if(hop) {
            var result=Trajectory.jump(t,pose.x,pose.z,floor,pose.yaw,pose.vx,pose.vz,
                                       dash||pose.sprinting,pose.sprinting);
            if(result!=Trajectory.Decision.RUN) {
                if(pose.sprinting || dash) {
                    // Cancel sprint before retrying at walking speed. Never jump into a blind corner.
                    hop=false;dash=false;forward=false;
                    if(recoverTicks==0) slow=12;
                } else if(result==Trajectory.Decision.DETOUR) return recover(t);
                else hop=false;
            }
        }
        if(staircase && !pose.grounded) {
            double a=Math.toRadians(pose.yaw);
            double coast=Math.max(0,9-air);
            double offset=(speed+.0196)*(1-Math.pow(.91,coast))/.09;
            for(double s=.32;s<offset+.84;s+=.10) {
                if(t.stand(Cell.at(pose.x-Math.sin(a)*s,floor+2,pose.z+Math.cos(a)*s))) {
                    forward=false;break;
                }
            }
        }
        if(ahead<0 && aligned) {
            if(air>0 && air<8) forward=false;
            if(++brakes>6 && pose.grounded) {brakes=0;return recover(t);}
        } else brakes=0;
        if(pose.grounded && !forward && ++timeout>27) {return stop(Result.STUCK);}
        if(forward)timeout=0;
        return command(Result.MOVING,forward,dash,hop);
    }
}
