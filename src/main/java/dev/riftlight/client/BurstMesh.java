package dev.riftlight.client;

import static net.minecraft.util.Mth.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** Full-bright facets, tapered ribbons and glyphs, in blocks relative to the heart of the rift.
 * Local +Z faces the viewer horizontally. No billowing dust or simulation of individual particles. */
class BurstMesh {
    private static final int[] ICE = {0x010310,0x031236,0x0c2b82,0x1758ed,0x079cff,0x56eeff,0xe9ffff};
    private static final int[] IRIS = {0x070115,0x190539,0x400b83,0x8024ec,0xb447ff,0xf195ff,0xffeeff};
    private final VertexConsumer out, glow;
    private final PoseStack.Pose pose;
    private final int[] c;
    private float shiftY;

    BurstMesh(VertexConsumer out, PoseStack.Pose pose, boolean violet) {
        this.out = out;
        this.glow = RiftShaders.active() ? RiftHalo.burstBuffer() : out;
        this.pose = pose;
        this.c = violet ? IRIS : ICE;
    }

    private static float unit(float t) { return clamp(t,0f,1f); }
    static float smooth(float from, float to, float t) {
        float k = unit((t-from)/(to-from));
        return k*k*(3-2*k);
    }

    static float noise(int id) {
        int h = id * 0x9e3779b9 + 0x3bd43b;
        h = (h ^ (h >>> 16)) * 0x85ebca6b;
        return ((h ^ (h >>> 13)) & 65535)/65536f;
    }

    final int ink(int key, float alpha) { return (int)(unit(alpha)*255+.5f)<<24 | c[key]; }

    final void vertex(float x, float y, float z, int argb) {
        vertex(glow,x,y,z,argb);
    }

    // Select the pass for a whole quad. Even a single fading corner needs alpha blending.
    private VertexConsumer strokeLayer(int a, int b) {
        return ((a & b) >>> 24) == 255 ? out : glow;
    }

    private void vertex(VertexConsumer layer, float x, float y, float z, int argb) {
        if (layer != out) {
            layer.addVertex(pose,x,y+shiftY,z).setColor(argb);
            return;
        }
        out.addVertex(pose,x,y+shiftY,z).setColor(argb).setUv(.5f,.5f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose,0,0,1);
    }

    final void stroke(float x,float y,float z,float bx,float by,float bz,float w,float w2,int a,int b) {
        float dx=bx-x, dy=by-y, inv=1/sqrt(dx*dx+dy*dy+.000001f);
        float nx=-dy*inv, ny=dx*inv;
        var layer = strokeLayer(a,b);
        vertex(layer,x+nx*w,y+ny*w,z,a); vertex(layer,x-nx*w,y-ny*w,z,a);
        vertex(layer,bx-nx*w2,by-ny*w2,bz,b); vertex(layer,bx+nx*w2,by+ny*w2,bz,b);
    }

    final void beam(float x,float y,float z,float bx,float by,float bz,float w,float w2,float alpha) {
        stroke(x,y,z,bx,by,bz,w*3.2f,w2*3.2f,ink(3,.23f*alpha),ink(4,.15f*alpha));
        stroke(x,y,z,bx,by,bz,w*1.55f,w2*1.55f,ink(4,alpha),ink(4,alpha));
        stroke(x,y,z,bx,by,bz,w*.63f,w2*.63f,ink(6,alpha),ink(5,alpha));
    }

    final void halo(float x,float y,float z,float rx,float ry,int key,float alpha,int slices) {
        int inner=ink(key,alpha), outer=ink(key,0);
        float px=rx, py=0;
        for (int i=1; i<=slices; i++) {
            float a=i*TWO_PI/slices, qx=cos(a)*rx, qy=sin(a)*ry;
            vertex(x,y,z,inner); vertex(x+px,y+py,z,outer);
            vertex(x+qx,y+qy,z,outer); vertex(x,y,z,inner);
            px=qx; py=qy;
        }
    }

    final void star(float x,float y,float z,float radius,float alpha) {
        if (radius<.008f || alpha<.02f) return;
        halo(x,y,z,1.35f*radius,1.35f*radius,4,alpha*.9f,8);
        for (int sign=-1; sign<=1; sign+=2) {
            stroke(x,y,z,x,y+radius*sign,z,radius*.17f,0,ink(6,alpha),ink(5,.5f*alpha));
            stroke(x,y,z,x+radius*sign*.82f,y,z,radius*.14f,0,ink(6,alpha),ink(5,.5f*alpha));
        }
    }

    // An orbit in 3D, with its short axis foreshortened by tilt. Angle roll is around the viewing axis.
    private void band(float r,float w,float height,float tilt,float roll,float z,
                      float start,float sweep,int key,float alpha) {
        if (alpha<.015f || r<=w) return;
        int n=Math.max(5,(int)(Math.abs(sweep)*(7+4*r)));
        float ax=cos(roll), ay=sin(roll), tx=cos(tilt), tz=sin(tilt);
        int col=ink(key,alpha);
        // The dark pupil must cover the back half of the disc even in packs that add emissive RGB.
        var layer = key != 0 && (col >>> 24) == 255 ? out : glow;
        float px=0, py=0, pz=0;
        for (int i=0; i<=n; i++) {
            float a=start+sweep*i/n, u=cos(a), v=sin(a);
            float x=ax*u-ay*v*tx, y=ay*u+ax*v*tx, d=v*tz;
            if (i>0) {
                vertex(layer,px*(r-w),height+py*(r-w),z+pz*(r-w),col);
                vertex(layer,px*(r+w),height+py*(r+w),z+pz*(r+w),col);
                vertex(layer,x*(r+w),height+y*(r+w),z+d*(r+w),col);
                vertex(layer,x*(r-w),height+y*(r-w),z+d*(r-w),col);
            }
            px=x; py=y; pz=d;
        }
    }

    private void ring(float r,float width,float y,float tilt,float roll,float z,float alpha) {
        band(r,width*3,y,tilt,roll,z,0,TWO_PI,3,.28f*alpha);
        band(r,width*1.45f,y,tilt,roll,z,0,TWO_PI,4,alpha);
        band(r,width*.48f,y,tilt,roll,z,0,TWO_PI,6,alpha);
    }

    private void glint(float strength) {
        if (strength<=0) return;
        float s=.55f+.45f*strength;
        halo(0,0,.34f,1.56f*s,1.65f*s,3,.7f*strength,24);
        halo(0,0,.34f,2.8f*s,.23f*s,5,strength,16);
        halo(0,0,.34f,.38f*s,1.87f*s,5,.8f*strength,16);
        star(0,0,.35f,1.6f*s,strength);
    }

    void prime(int style,float q) {
        float a=smooth(0,.18f,q), speed=q+q*q;
        if (style==1) {
            for (int i=0; i<9; i++) {
                float angle=i*TWO_PI/9 + speed*.76f;
                float d=(1.12f-.69f*q*q)*(.83f+.24f*noise(i));
                float x=cos(angle)*d,y=sin(angle)*d,z=.51f*sin(i*42f+q*5);
                shard(x,y,z,angle-1.3f+2*q,.09f+.16f*q,i+speed*3,a);
                star(x,y,z+.06f,.04f*(1+sin(i+q*12)),a);
            }
        } else if (style==2) {
            float r=.64f+.37f*q;
            ring(r,.016f,-.77f,HALF_PI,0,0,a);
            band(r*.84f,.011f,-.77f,HALF_PI,0,0,0,TWO_PI,5,a);
            for (int i=0; i<8; i++) {
                float u=i*PI/4+speed*2, h=-.65f+q*(.8f+.75f*sin(i*4f+q*5));
                sigil(r*cos(u),h,r*sin(u),.08f+.06f*q,0,a);
            }
        } else {
            for (int i=0; i<3; i++) {
                float tilt=1.18f+.15f*sin(q*3+i), roll=i*PI/3+speed*.5f;
                float r=1.01f-.49f*q*q, u=speed*5+2.4f*i;
                for (int j=0; j<3; j++) {
                    band(r,.008f+.006f*j,0,tilt,roll,0,u-2.4f+j*.8f,.8f,3+j,a*(.52f+j*.24f));
                }
                float x=r*cos(u), y=r*sin(u)*cos(tilt);
                star(x*cos(roll)-y*sin(roll),x*sin(roll)+y*cos(roll),r*sin(u)*sin(tilt),.12f,a);
            }
        }
        if (q>.8f) {
            float blink=smooth(.8f,1,q);
            halo(0,0,.41f,.85f,.91f,4,blink*.45f,16);
            star(0,0,.42f,blink*.49f,.91f);
        }
    }

    void explode(int style,float t) {
        switch (style) {
            case 1 -> fracture(t);
            case 2 -> seal(t);
            case 3 -> vortex(t, false);
        }
    }

    /** A dark split crystal with independently rotating faces, and a razor-bright bevel. */
    final void shard(float x,float y,float z,float angle,float size,float spin,float alpha) {
        if (size<.015f || alpha<.015f) return;
        float dx=size*cos(angle), dy=size*sin(angle), width=.25f+.17f*cos(spin);
        float tx=x+.71f*dx, ty=y+.71f*dy, bx=x-.43f*dx, by=y-.43f*dy;
        float lx=x-.13f*dx-dy*width, ly=y-.13f*dy+dx*width;
        float rx=x+.06f*dx+dy*width*.61f, ry=y+.06f*dy-dx*width*.61f;
        float dz=size*.16f*sin(spin);
        vertex(tx,ty,z,ink(5,alpha)); vertex(lx,ly,z-dz,ink(2,alpha));
        vertex(bx,by,z,ink(0,alpha)); vertex(bx,by,z,ink(0,alpha));
        vertex(tx,ty,z,ink(1,alpha)); vertex(rx,ry,z+dz,ink(0,alpha));
        vertex(bx,by,z,ink(3,alpha)); vertex(bx,by,z,ink(3,alpha));
        float edge=.035f*size;
        stroke(tx,ty,z,lx,ly,z-dz,edge*.35f,edge,ink(6,alpha),ink(5,alpha));
        stroke(lx,ly,z-dz,bx,by,z,edge,.004f,ink(5,alpha),ink(3,alpha));
        stroke(rx,ry,z+dz,tx,ty,z,edge,0,ink(4,alpha),ink(6,alpha));
    }

    private void fracture(float t) {
        float rise=1-(float)Math.exp(-t*.52f), fade=1-smooth(6,18,t);
        // The crack propagates node by node. Branches hold their placement until they burn out.
        if (fade>0) {
            for (int i=0; i<10; i++) {
                float angle=(i+.21f+.39f*noise(i))*TWO_PI/10, u=cos(angle),v=sin(angle);
                float len=(1.75f+.97f*noise(39*i))*(v<0?.74f:1);
                float x=0,y=0;
                for (int j=1; j<=6; j++) {
                    float r=j/6f, b=(noise(i*11+j)-.5f)*.55f;
                    float xp=r*len*u-v*b,yp=r*len*v+u*b;
                    float a=fade*smooth(j*.56f-1.6f,j*.56f,t);
                    if (a>0) {
                        float w=(.024f+.037f*(1-r))*(.5f+.5f*fade);
                        float z=.14f+.014f*i;
                        halo(xp,yp,z,.28f,.28f,4,.42f*a,8);
                        stroke(x,y,z,xp,yp,z,w*1.68f,j==6?0:w,ink(1,a),ink(0,a));
                        beam(x,y,z,xp,yp,z,w*.75f,w*(j==6?0:.31f),a);
                        if (j==3 || j==5) {
                            float sign=j==3?1:-1;
                            beam(xp,yp,z,xp+.23f*u-.33f*v*sign,yp+.23f*v+.33f*u*sign,z,w*.56f,0,a);
                        }
                    }
                    x=xp; y=yp;
                }
            }
        }
        for (int i=0; i<32; i++) {
            float age=unit((t-1.6f*noise(9*i))/(22+8*noise(2*i)));
            float back=smooth(.42f,1,age);
            float a=i*2.39996f+.22f*noise(i)+back*.79f;
            float r=(1.16f+1.27f*noise(i*17))*rise*(1-.93f*back);
            float x=cos(a)*r,y=sin(a)*r*(sin(a)<0?.62f:.94f);
            float z=.27f+.71f*sin(34f*i)*rise*(1-back);
            float shine=sin(age*PI), w=(.19f+.51f*noise(7*i))*(1-back)*rise;
            float k=1-smooth(.62f,1,age);
            if (i%3==0) beam(.38f*x,.38f*y,z,x,y,z,0,.028f,fade*.64f);
            shard(x,y,z,a+t*(.07f+.24f*noise(i*59)),w,i+t*.29f,k);
            if (i%2==0) star(x+w*.2f,y+w*.1f,z+.1f,(.07f+.11f*noise(i))*shine,k);
        }
        for (int i=0; i<34; i++) {
            float u=unit(t/(13+noise(13*i)*19)), a=i*2.39996f+u*.33f;
            float d=(1.5f+noise(17*i)*1.38f)*(1-(1-u)*(1-u)*(1-u));
            float dx=cos(a),dy=sin(a), k=sin(PI*u);
            float z=.35f+sin(i*53f)*.65f;
            stroke(dx*d,dy*d,z,dx*(d+.22f*k),dy*(d+.22f*k),z,.005f,.025f*k,ink(3,0),ink(5,k));
            if (i%3==0) star(dx*d,dy*d,z,.1f*k,k);
        }
        glint(1-smooth(1,7,t));
    }

    /** A hollow lozenge with a cutout and a bright floating centre. */
    private void sigil(float x,float y,float z,float r,float a,float alpha) {
        float dx=r*sin(a),dy=r*cos(a);
        for (int i=-1; i<=1; i+=2) {
            float u=x+dy*.59f*i,v=y-dx*.59f*i;
            stroke(x-dx,y-dy,z,u,v,z,.055f*r,.13f*r,ink(6,alpha),ink(4,alpha));
            stroke(x+dx,y+dy,z,u,v,z,.055f*r,.13f*r,ink(6,alpha),ink(4,alpha));
        }
        stroke(x-dx*.37f,y-dy*.37f,z,x+dx*.37f,y+dy*.37f,z,.14f*r,.1f*r,ink(4,alpha),ink(6,alpha));
    }

    private void seal(float t) {
        float alpha=1-smooth(15,26,t), glide=t*.053f+smooth(13,27,t)*1.28f;
        float grow=1-(float)Math.exp(-t*.5f);
        float r=(.31f+1.19f*grow)*(1-.83f*smooth(14,27,t));
        // Zodiac behind the portal and an independent ground seal sweeping across the grass.
        if (alpha>0) {
            float rr=.46f+2.15f*grow;
            ring(rr,.028f,-1.19f,HALF_PI,0,0,alpha);
            band(rr*.87f,.015f,-1.19f,HALF_PI,0,0,0,TWO_PI,5,alpha);
            for (int i=0; i<8; i++) {
                band(rr*.93f,.031f,-1.19f,HALF_PI,0,0,i*PI/4-glide,.45f,4,alpha);
            }
            shiftY=.32f*grow;
            halo(0,0,-.25f,r*1.28f,r*1.28f,2,.74f*alpha,32);
            ring(r,.028f,0,0,0,.095f,alpha);
            ring(r*.76f,.014f,0,0,0,.095f,alpha);
            band(r*.96f,.009f,0,0,0,.095f,0,TWO_PI,5,alpha);
            for (int i=0; i<8; i++) {
                float a=i*PI/4+glide, b=a+HALF_PI;
                float x=r*cos(a), y=r*sin(a);
                // Two interlocked squares turn within the graduated ring.
                stroke(x*.76f,y*.76f,-.11f,cos(b)*r*.76f,sin(b)*r*.76f,-.11f,
                        .011f,.011f,ink(5,alpha),ink(4,alpha));
                band(r*.69f,.016f,0,0,0,-.09f,a+.08f,.54f,5,alpha);
                star(x*.76f,y*.76f,-.07f,.12f,alpha);
                float u=i*PI/4-.77f*glide;
                float h=i%2==0?.25f:.16f;
                sigil(r*1.13f*cos(u),r*1.13f*sin(u),.15f,h*grow,HALF_PI-u,alpha);
            }
            for (int i=0; i<40; i++) {
                float a=i*TWO_PI/40+glide;
                float x=r*cos(a),y=r*sin(a);
                if (i%5==0) {
                    sigil(x*.86f,y*.86f,.11f,r*.105f,HALF_PI-a,alpha);
                } else {
                    stroke(.88f*x,.88f*y,.1f,.94f*x,.94f*y,.1f,.015f,.007f,ink(5,alpha),ink(4,alpha));
                }
            }
            shiftY=0;
        }
        for (int i=0; i<18; i++) {
            float angle=i*TWO_PI/18+.33f;
            float u=unit((t-1.6f*noise(i))/(19+13*noise(7*i)));
            float x=cos(angle)*(1.63f+.82f*noise(i))*grow, z=sin(angle)*1.28f;
            float y=-1.17f+(1.8f+1.79f*noise(5*i))*(1-(1-u)*(1-u));
            float size=sin(u*PI), bottom=-1.18f+smooth(.36f,1,u)*(y+1.18f);
            stroke(x,bottom,z,x,y,z,.11f*size,.038f*size,ink(3,.08f*size),ink(4,.32f*size));
            stroke(x,bottom,z,x,y,z,.004f,.017f*size,ink(4,0),ink(5,size));
            star(x,y,z,(.11f+.13f*noise(2*i))*size,size);
            if (i%2==0) sigil(x,y-.29f,z,.13f*size,0,size);
        }
        glint(1-smooth(0,6,t));
    }

    // Adjacent ribbon segments share both edge vertices. This keeps the glow continuous in tight turns.
    private void ribbon(float x,float y,float px,float py,float u,float v,float pu,float pv,
                        float width,int from,int to) {
        vertex(x+px*width,y+py*width,.2f,from); vertex(x-px*width,y-py*width,.2f,from);
        vertex(u-pu*width,v-pv*width,.2f,to); vertex(u+pu*width,v+pv*width,.2f,to);
    }

    /** A ground-hugging ripple and ballistic crystal splinters at the actual hit point.
     * All heights are local to the impact, not the middle of the 2.5-block door. */
    void splash(float age) {
        float k=unit(age/14), ease=1-(1-k)*(1-k)*(1-k), fade=1-smooth(3,13,age);
        float radius=.08f+1.04f*ease;
        if (fade>0) {
            ring(radius,.018f,.018f,HALF_PI,0,0,fade);
            band(radius*.79f,.036f,.022f,HALF_PI,0,0,0,TWO_PI,4,.47f*fade);
            for(int i=0; i<6; i++){
                band(radius*.91f,.024f,.032f,HALF_PI,0,0,i*PI/3+k,.53f,5,fade);
            }
            float flash=1-smooth(0,6,age);
            halo(0,.10f,0,.95f,.16f,4,.82f*flash,20);
            halo(0,.10f,0,.61f,.10f,6,flash,16);
        }
        for (int i=0;i<24;i++) {
            float t=unit((age-noise(i+7)*1.5f)/(7.4f+noise(3*i+1)*5.1f));
            if (t<=0 || t>=1) continue;
            float a=i*2.39996f+noise(41*i)*.22f;
            float distance=(.47f+noise(5*i+11)*.78f)*t*(1.55f-.55f*t);
            float arc=.12f+.36f*noise(i*91+7), y=.052f+4*arc*t*(1-t);
            float x=distance*cos(a), z=distance*sin(a);
            float alpha=1-smooth(.55f,1,t);
            float size=(.13f+.18f*noise(7*i+2))*alpha;
            float b=Math.max(0,t-.17f), tailY=.052f+4*arc*b*(1-b);
            float back=b*(1.55f-.55f*b)/(t*(1.55f-.55f*t));
            beam(x*back,tailY,z*back,x,y,z,0,.016f,alpha*.78f);
            if (i%3!=0) shard(x,y,z,a+t*4,size,i+t*7,alpha);
            if (i%2==0) star(x,y,z+.01f,size*.39f,alpha);
        }
    }

    void bottleVortex(float age) {
        vortex(age, true);
    }

    private void vortex(float t, boolean compact) {
        float grow=1-(float)Math.exp(-.54f*t), drain=smooth(6,22,t), fade=1-smooth(12,22,t);
        float spin=.119f*t+drain*3.8f, roll=.32f+sin(t*.21f)*.15f;
        float r=(.28f+.67f*grow)*(1-drain);
        shiftY=.17f*grow*(1-drain);
        if (fade>0) {
            halo(0,0,.18f,2.37f*r,2.37f*r,2,.88f*fade,32);
            // Spiral ribbons taper into the horizon. Their heads and tails fall in at different rates.
            int arms=compact?6:12, segments=compact?14:25;
            for (int i=0; i<arms; i++) {
                float x=0,y=0,px=0,py=0, phase=i*TWO_PI/arms+spin;
                float radius=(1.62f+noise(19*i)*1.08f)*grow*(1-.86f*drain);
                boolean longArm=i%3==0;
                for (int j=0; j<=segments; j++) {
                    float k=(float)j/segments, a=phase+3.48f*(1-k)*(1-k);
                    float d=.63f*r+k*(radius-.63f*r);
                    float ax=cos(a), ay=sin(a);
                    float nx=d*ax,ny=d*ay*.83f;
                    float width=(longArm?.139f:.047f)*sin(k*PI)*(1-.7f*k)*fade;
                    // Analytic normal to the elliptical spiral.
                    float dr=radius-.63f*r, turn=-6.96f*(1-k)*d;
                    float tx=ax*dr-ay*turn,ty=.83f*(ay*dr+ax*turn);
                    float inv=width/sqrt(tx*tx+ty*ty+.000001f);
                    float pu=-ty*inv,pv=tx*inv;
                    if (j>0) {
                        int glow=ink(3,.21f*fade), edge=ink(longArm?4:3,fade);
                        if (!compact) ribbon(x,y,px,py,nx,ny,pu,pv,2.8f,glow,glow);
                        ribbon(x,y,px,py,nx,ny,pu,pv,1.6f,glow,glow);
                        ribbon(x,y,px,py,nx,ny,pu,pv,1,edge,edge);
                        ribbon(x,y,px,py,nx,ny,pu,pv,.37f,ink(6,(1.04f-k)*fade),ink(6,(1-k)*fade));
                    }
                    x=nx; y=ny; px=pu; py=pv;
                }
            }
            // An opaque blue-black pupil eats the inner arms. The luminous disc passes both behind and in front.
            ring(r*1.86f,.047f,0,1.31f,roll,.09f,fade);
            ring(r*1.56f,.022f,0,1.31f,roll,.09f,fade);
            for (int j=0; j<arms; j++) {
                float a=noise(7*j)*TWO_PI+spin*(1+j*.08f);
                float size=(1.22f+noise(j)*1.34f)*r;
                band(size,.013f+.016f*noise(3*j),0,1.31f,roll,.09f,a,.8f+noise(5*j),3+j%4,fade);
            }
            float depth=.24f;
            halo(0,0,depth,r,r,0,fade,compact ? 24 : 48);
            band(r*.5f,r*.499f,0,0,0,depth,0,TWO_PI,0,fade);
            ring(r,.056f*fade,0,0,0,depth+.01f,fade);
            band(r*.93f,.012f,0,0,0,depth+.02f,spin,TWO_PI,4,fade);
            for(int i=0; i<3; i++) {
                float a=spin+i*TWO_PI/3;
                band(r*1.08f,.022f,0,0,0,depth+.03f,a,1.35f,5,fade);
                star(cos(a)*r,sin(a)*r,depth+.04f,.19f*fade,fade);
            }
            for (int i=0; i<(compact?8:24); i++) {
                float a=i*2.39f+spin*.46f;
                float u=r*sqrt(noise(i*793))*.82f;
                float size=(.022f+noise(31*i)*.044f)*(.55f+.45f*sin(t*.51f+i*2.2f));
                star(cos(a)*u,sin(a)*u,depth+.04f,size,.77f*fade);
            }
            // The front half of the disc crosses the pupil; the rear half was drawn underneath.
            band(r*1.86f,.122f,0,1.31f,roll,.09f,0,PI,3,.26f*fade);
            band(r*1.86f,.065f,0,1.31f,roll,.09f,0,PI,4,fade);
            band(r*1.86f,.026f,0,1.31f,roll,.09f,0,PI,6,fade);
            band(r*1.56f,.028f,0,1.31f,roll,.09f,0,PI,5,fade);
        }
        // Diffuse outer dust resolves into fine light trails as it accelerates inwards.
        for (int i=0; i<(compact?16:48); i++) {
            float u=unit((t-2*noise(19*i))/(17+13*noise(i)));
            float a=i*2.39996f+.45f*noise(37*i)+1.97f*u+3.24f*u*u;
            float d=(1.49f+1.31f*noise(5*i))*grow*(1-u*u);
            float amp=sin(PI*u), tail=.04f+u*.28f;
            float z=.19f+.36f*sin(a*3), x=d*cos(a), y=d*sin(a)*.83f;
            stroke((d+.12f)*cos(a-tail),(d+.12f)*sin(a-tail)*.83f,z,x,y,z,0,.022f*amp,ink(3,.16f),ink(5,amp));
            star(x,y,z,.126f*amp,amp);
        }
        glint(.63f*(1-smooth(0,4,t))+.48f*smooth(13,17,t)*(1-smooth(17,22,t)));
    }
}
