package dev.riftlight.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.riftlight.RiftStalker;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Geometry in model pixels. The front and rear cavities meet at an opaque, unlit dark centre. */
final class StalkerCore {
    private static final int[] BLUE={0xff01020b,0xff040d24,0xff092864,0xff124ebf,0xff1b93ff,0xff53deff,0xffe4ffff};
    private static final int[] VIOLET={0xff05020b,0xff140626,0xff310a6f,0xff6a18b9,0xffac42ff,0xffe088ff,0xffffeaff};
    private final VertexConsumer out;
    private final int[] c;
    private final int style;
    private final float t, charge;
    private PoseStack.Pose matrix;

    private StalkerCore(VertexConsumer out,RiftStalker mob,float age,float charge) {
        this.out=out;
        this.style=mob.style();
        this.c=mob.kind().randomOffset?VIOLET:BLUE;
        this.t=age*.091f + mob.getId()*.27f + 1.6f*charge*charge;
        this.charge=charge;
    }

    static void draw(StalkerModel model, PoseStack pose, MultiBufferSource buffers,
                     RiftStalker mob, float age, float charge, Vec3 eye) {
        if (eye.distanceToSqr(mob.position()) <= 32 * 32 || mob.style() == RiftStalker.CROWN) {
            drawFull(model, pose, buffers, mob, age, charge);
            return;
        }
        var core = beginBody(model, pose, buffers, mob, age, charge);
        core.distantWell();
        if (core.style == RiftStalker.ECLIPSE) core.disk(3);
        else core.shell(pose);
        pose.popPose();
    }

    private static StalkerCore beginBody(StalkerModel model, PoseStack pose, MultiBufferSource buffers,
                                         RiftStalker mob, float age, float charge) {
        var core=new StalkerCore(buffers.getBuffer(RiftLayers.SOLID.current()),
                mob,age,charge);
        pose.pushPose();
        model.root().getChild("body").translateAndRotate(pose);
        pose.scale(1/16f,1/16f,1/16f);
        pose.translate(0,StalkerVoid.CENTER,0);
        core.matrix=pose.last();
        return core;
    }

    static void drawFull(StalkerModel model, PoseStack pose, MultiBufferSource buffers,
                         RiftStalker mob, float age, float charge) {
        var core = beginBody(model, pose, buffers, mob, age, charge);
        if (core.style == RiftStalker.CROWN) {
            core.well();
            core.motes();
        } else {
            core.detailedWell();
            core.detailedMotes();
            if (core.style == RiftStalker.ECLIPSE) core.disk(1);
            else core.shell(pose);
        }
        pose.popPose();
        if (core.style == RiftStalker.CROWN) {
            pose.pushPose();
            model.root().getChild("head").translateAndRotate(pose);
            pose.scale(1/16f,1/16f,1/16f);
            pose.translate(0,-6.04f+.17f*Mth.sin(core.t),2.44f);
            core.matrix=pose.last();
            core.crown();
            pose.popPose();
        }
    }

    private void vertex(float x,float y,float z,int color) {
        out.addVertex(matrix,x,y,z).setColor(color).setUv(.5f,.5f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(matrix,0,0,-1);
    }

    private int color(float v) {
        v=Mth.clamp(v,0,6);
        int lo=(int)v, a=c[lo], b=c[Math.min(6,lo+1)];
        int f=(int)((v-lo)*256);
        int rb=(((a&0xff00ff)*(256-f)+(b&0xff00ff)*f)>>>8)&0xff00ff;
        int g=(((a&0xff00)*(256-f)+(b&0xff00)*f)>>>8)&0xff00;
        return 0xff000000|rb|g;
    }

    // Both high-density apertures use the same contour as the matching skin cutout.
    private static final int N=48;
    private static final float ANGLE=Mth.TWO_PI/N;
    private static final float[][] X=new float[2][N+1], Y=new float[2][N+1];

    static {
        for (int k=0;k<2;k++) for(int i=0;i<=N;i++) {
            double a=i*StalkerVoid.TAU/N;
            double r = k + 1 == RiftStalker.ECLIPSE ? StalkerVoid.ECLIPSE_RADIUS : StalkerVoid.shardRadius(a);
            X[k][i]=(float)(r*Math.cos(a));
            Y[k][i]=(float)(r*Math.sin(a));
        }
    }

    private void strip(int i,int next,float start,float z1,float end,float z2,int a,int b) {
        float[] x=X[style-1],y=Y[style-1];
        vertex(x[i]*start,y[i]*start,z1,a);
        vertex(x[next]*start,y[next]*start,z1,a);
        vertex(x[next]*end,y[next]*end,z2,b);
        vertex(x[i]*end,y[i]*end,z2,b);
    }

    // Preserve the moving lip on both sides. At distance the two inner steps and
    // individual sparks are subpixel. Sample the more irregular Shard rim more often.
    private void distantWell() {
        int step = style == RiftStalker.ECLIPSE ? 3 : 2;
        float spin = t * 1.9f;
        for (int i=0; i<N; i+=step) {
            float a = ANGLE*i;
            float curl = Mth.sin(a*3-spin) + .35f*Mth.cos(a*7-spin);
            int shine = color(5.22f+curl*.88f+charge), mid = color(3.35f+curl*.83f);
            for (int side=-1; side<=1; side+=2) {
                strip(i,i+step,1.22f,1.92f*side,.948f,2.06f*side,mid,shine);
                strip(i,i+step,.948f,2.06f*side,.69f,0,shine,c[0]);
            }
            strip(i,i+step,.69f,0,0,0,c[0],0xff000002);
        }
    }

    private void detailedWell() {
        float spin=t*1.9f;
        for(int i=0;i<N;i++) {
            float a=ANGLE*i;
            float curl=Mth.sin(a*3-spin)+.35f*Mth.cos(a*7-spin);
            int shine=color(5.22f+curl*.88f+charge);
            int mid=color(3.35f+curl*.83f);
            for(int side=-1;side<=1;side+=2) {
                // Intersect the four-pixels-per-unit cutout just below the surface.
                strip(i,i+1,1.19f,1.92f*side,.948f,2.06f*side,mid,shine);
                strip(i,i+1,.948f,2.06f*side,.832f,1.68f*side,shine,mid);
                strip(i,i+1,.832f,1.68f*side,.69f,.98f*side,mid,c[0]);
                strip(i,i+1,.69f,.98f*side,.54f,0,c[0],0xff000006);
            }
            strip(i,i+1,.54f,0,0,0,0xff000006,0xff000002);
        }
        for(int i=0;i<7;i++) {
            float a=i*2.4f+.63f*t;
            float radius=1.03f+.24f*Mth.sin(i*8+t);
            float x=Mth.cos(a)*radius,y=Mth.sin(a)*radius;
            float size=.026f+.03f*(1+Mth.sin(a*2));
            int shine=color(2.55f+1.7f*Mth.sin(i+.87f*t));
            square(x,y,-.47f,size,shine);
            square(x,y,.47f,size,shine);
        }
    }

    // Small free sparks spiral into the opening; no particle entities or server ticks required.
    private void detailedMotes() {
        for (int i=0;i<18;i++) {
            float u=(t*(.18f+.02f*(i%3))+i*.618034f)%1;
            float angle=i*2.4f+u*2.95f;
            float r=(1-u*u)*(5.8f+.51f*Mth.cos(3*angle))+.95f;
            float x=r*Mth.cos(angle), y=r*Mth.sin(angle);
            float z=(i%3==0?1:-1)*(2.55f+.62f*Mth.sin(i*3+angle));
            float size=(.055f+.052f*(i%3))*Mth.sin(u*Mth.PI);
            square(x,y,z,size,color(3.9f+1.55f*Mth.sin(angle+u*5)));
        }
    }

    private void wall(float x,float y,float x2,float y2,float z,float z2,int col) {
        vertex(x,y,z,col);vertex(x2,y2,z,col);
        vertex(x2,y2,z2,col);vertex(x,y,z2,col);
    }

    private void recess(int x,int y,int x2,int y2) {
        float light=2.62f+.79f*Mth.sin(t*2.2f+x+y*1.7f)+charge;
        int near=color(light),deep=color(light*.28f);
        for(int side=-1;side<=1;side+=2) {
            wall(x,y,x2,y2,2*side,side,near);
            wall(x,y,x2,y2,side,0,deep);
        }
    }

    // Both openings and all four wall directions use the skin's exact, unmirrored cell grid.
    private void well() {
        for(int y=0;y<StalkerVoid.HEIGHT;y++) for(int x=0;x<StalkerVoid.WIDTH;x++) {
            if(StalkerVoid.cell(style,x,y)!='#')continue;
            int u=x-StalkerVoid.WIDTH/2, v=y-StalkerVoid.CENTER;
            square(u+.5f,v+.5f,0,.5f,0xff010107);
            if(StalkerVoid.cell(style,x-1,y)!='#')recess(u,v,u,v+1);
            if(StalkerVoid.cell(style,x+1,y)!='#')recess(u+1,v,u+1,v+1);
            if(StalkerVoid.cell(style,x,y-1)!='#')recess(u,v,u+1,v);
            if(StalkerVoid.cell(style,x,y+1)!='#')recess(u,v+1,u+1,v+1);
        }
        for(int i=0;i<2;i++){
            float a=i*3.2f+t*.84f, x=Mth.cos(a)*.78f,y=Mth.sin(a)*.88f;
            int glint=color(1.22f+.93f*Mth.sin(a*1.48f));
            square(x,y,-.4f,.17f,glint);
            square(x,y,.4f,.17f,glint);
        }
    }

    // Small free sparks spiral into the opening; no particle entities or server ticks required.
    private void motes() {
        for (int i=0;i<8;i++) {
            float u=(t*(.18f+.02f*(i%3))+i*.618034f)%1;
            float angle=i*2.4f+u*2.95f;
            float r=(1-u*u)*(5.8f+.51f*Mth.cos(3*angle))+.95f;
            float x=r*Mth.cos(angle), y=r*Mth.sin(angle);
            float z=(i%3==0?1:-1)*(2.55f+.62f*Mth.sin(i*3+angle));
            float size=(.18f+.035f*(i%3))*Mth.sin(u*Mth.PI);
            square(x,y,z,size,color(3.9f+1.55f*Mth.sin(angle+u*5)));
        }
    }

    private void square(float x,float y,float z,float d,int col) {
        vertex(x-d,y-d,z,col);vertex(x+d,y-d,z,col);
        vertex(x+d,y+d,z,col);vertex(x-d,y+d,z,col);
    }

    // Legacy crown, retained for existing Style 3 entities.
    private record Tile(int x, int y, int edges, float angle, boolean outer) {}

    private static boolean inside(int x,int y,float min,float max) {
        float r=(x+.5f)*(x+.5f)+(y+.5f)*(y+.5f);
        return r>=min*min && r<=max*max;
    }

    private static Tile[] ring(float min,float max) {
        var result=new java.util.ArrayList<Tile>();
        int n=Mth.ceil(max);
        for(int y=-n;y<n;y++) for(int x=-n;x<n;x++) {
            if(!inside(x,y,min,max))continue;
            int edges=(inside(x-1,y,min,max)?0:1) | (inside(x+1,y,min,max)?0:2)
                    | (inside(x,y-1,min,max)?0:4) | (inside(x,y+1,min,max)?0:8);
            result.add(new Tile(x,y,edges,(float)Math.atan2(y+.5,x+.5),
                    !inside(x,y,min,(min+max)*.5f)));
        }
        return result.toArray(Tile[]::new);
    }

    private static final Tile[] HALO=ring(5.89f,6.97f);

    private void tiles(Tile[] ring,float depth) {
        for(Tile cell:ring) {
            int x=cell.x,y=cell.y;
            float phase=cell.angle*4+2*t;
            float power=4.48f+1.18f*Mth.cos(phase)+charge;
            if(cell.outer)power-=.65f;
            int face=color(power),rim=color(power-1.59f);
            square(x+.5f,y+.5f,-depth,.5f,face);
            square(x+.5f,y+.5f,depth,.5f,face);
            if((cell.edges&1)!=0)wall(x,y,x,y+1,-depth,depth,rim);
            if((cell.edges&2)!=0)wall(x+1,y,x+1,y+1,-depth,depth,rim);
            if((cell.edges&4)!=0)wall(x,y,x+1,y,-depth,depth,rim);
            if((cell.edges&8)!=0)wall(x,y+1,x+1,y+1,-depth,depth,rim);
        }
    }

    // Keep the lanes distinct at standing eye height, including at the 3-block fuse distance.
    private static float diskHeight(float x, float z) {
        return -.29f*x + .40f*z;
    }

    private void orbit(float a,float radius,float h,int col) {
        float x=Mth.cos(a)*radius,z=Mth.sin(a)*radius;
        vertex(x,h+diskHeight(x,z),z,col);
    }

    // Tilted, differentially rotating bands. The rear arcs really pass behind the body.
    private void disk(int step) {
        float expansion=charge*.48f;
        float span=ANGLE*step;
        for(int band=0;band<4;band++) {
            // Even the 16-sided distant ring clears the 8 x 4 torso at every angle:
            // 4.72 * cos(pi / 16) > sqrt(4^2 + 2^2). Both use the same body transform.
            float r=4.72f+band*.50f+expansion;
            float width=band==0?.38f:band==1?.32f:band==2?.20f:.10f;
            float h=band==1?-.1f:0;
            for(int j=0;j<N;j+=step) {
                float a=ANGLE*j+(1.52f-.26f*band)*t;
                float p=.5f+.5f*Mth.cos(j*ANGLE*3+band*1.23f);
                if(band>1 && p<.27f)continue;
                int lo=color(2.0f+p*1.4f),hi=color(5.2f+p+charge-band*.62f);
                orbit(a,r,h,lo);orbit(a+span,r,h,lo);
                orbit(a+span,r+width,h,hi);orbit(a,r+width,h,hi);
                if(band<2){
                    orbit(a,r+width,h,hi);orbit(a+span,r+width,h,hi);
                    orbit(a+span,r+width,h+.13f,lo);orbit(a,r+width,h+.13f,lo);
                }
            }
        }
        for(int j=0;j<12;j++){
            float a=j*2.4f+t*.88f,r=6.9f+expansion+Mth.sin(a*3)*.38f;
            float x=Mth.cos(a)*r,z=Mth.sin(a)*r;
            float y=diskHeight(x,z)+.37f*Mth.sin(j+t);
            square(x,y,z,j%4==0?.145f:.085f,color(4.1f+1.6f*Mth.sin(a*2)));
        }
    }

    // A broken obsidian casing opens away from the waist as the fuse burns.
    private void shell(PoseStack pose) {
        for(int side=-1;side<=1;side+=2) for(int k=0;k<5;k++) {
            float wave=Mth.sin(t*.84f+side*2+k*1.78f);
            float x=side*((k<2?4.03f:k==2?5.14f:4.64f)+.17f*wave+charge*.84f);
            float y=switch(k) { case 0 -> -1.97f; case 1 -> 1.8f; case 2 -> -.25f;
                case 3 -> -3.68f; default -> 3.64f; };
            float z=k==2?.16f:-1.6f;
            float height=k<2?1.79f:k==2?1.21f:.62f;
            pose.pushPose();
            pose.translate(x,y+.24f*wave,z+.24f*Mth.cos(k+t));
            pose.mulPose(Axis.ZP.rotation(side*((k==0 || k==4?.39f:-.34f)+.15f*wave)));
            pose.mulPose(Axis.YP.rotation(side*(.37f+.33f*wave)));
            pose.scale(k<2?.77f:.44f,height,k<2?.83f:.46f);
            matrix=pose.last();
            for(int j=0;j<4;j++) {
                float a=j*Mth.HALF_PI,b=a+Mth.HALF_PI;
                float ax=Mth.cos(a),az=Mth.sin(a),bx=Mth.cos(b),bz=Mth.sin(b);
                int facet=side*(ax+bx)<0 ? color(3.25f+.85f*wave) : color(1.45f+.48f*wave);
                int edge=color(4.2f+.9f*wave+charge);
                for(int dir=-1;dir<=1;dir+=2){
                    vertex(ax,0,az,facet);vertex(bx,0,bz,facet);
                    vertex(bx*.34f,dir*.76f,bz*.34f,c[0]);vertex(ax*.34f,dir*.76f,az*.34f,c[0]);
                    vertex(ax*.34f,dir*.76f,az*.34f,edge);vertex(bx*.34f,dir*.76f,bz*.34f,edge);
                    vertex(0,dir,0,c[5]);vertex(0,dir,0,c[5]);
                }
            }
            pose.popPose();
        }
        matrix=pose.last();
        for(int j=0;j<14;j++) {
            float u=(t*.13f+j*.381966f)%1;
            float a=j*2.4f+u*1.7f;
            float x=(j%2==0?1:-1)*(4.98f+.9f*Mth.sin(a)+.2f*charge);
            square(x,4.7f-9.4f*u,Mth.cos(a)*1.78f,Mth.sin(u*Mth.PI)*.13f,color(4+Mth.cos(a)));
        }
    }

    private void band(float a,float r,float z,int col) {
        vertex(Mth.cos(a)*r,Mth.sin(a)*r,z,col);
    }

    private void crown() {
        tiles(HALO,.32f);
        for(int i=0;i<6;i++) {
            float a=i*Mth.PI/3-.165f*t;
            int col=color(5.5f+.5f*Mth.sin(i+t));
            band(a,5.39f,-.36f,c[3]);band(a-.125f,6.44f,-.36f,col);
            band(a,7.66f,-.36f,c[4]);band(a+.125f,6.44f,-.36f,col);
            band(a,5.98f,-.39f,c[1]);band(a-.057f,6.44f,-.39f,c[1]);
            band(a,6.98f,-.39f,c[1]);band(a+.057f,6.44f,-.39f,c[1]);
        }
    }
}
