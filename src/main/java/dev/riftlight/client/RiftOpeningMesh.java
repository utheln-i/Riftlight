package dev.riftlight.client;

import static net.minecraft.util.Mth.PI;
import static net.minecraft.util.Mth.sin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

/** Bottle-only light, in blocks about the actual portal centre. The splash is a separate pass. */
final class RiftOpeningMesh extends BurstMesh {
    private static final float H = 1.25f;

    RiftOpeningMesh(VertexConsumer out, PoseStack.Pose pose, boolean violet) {
        super(out, pose, violet);
    }

    // A fast upward stroke splits into two curling, outward-moving luminous edges.
    void open(float t) {
        float draw = smooth(2, 8, t);
        float split = smooth(6, 17, t);
        float fade = 1 - smooth(10, 18, t);
        float y = -H + 2.70f * draw;
        if (fade > 0) {
            float x = y * .19f * (1 - split);
            float head = 1 - smooth(7, 11, t);
            halo(x,y,.19f,.77f,.16f,4,head,12);
            star(x,y,.21f,.32f,head);
            float flash = smooth(4, 7, t) * (1-smooth(7, 13, t));
            halo(0,0,.1f,.55f,1.65f,4,.64f*flash,16);
            halo(0,0,.1f,1.57f,.105f,5,.88f*flash,12);
            for (int sign = -1; sign <= 1; sign += 2) {
                float px=0, py=0, w=0, inner=0;
                for (int i=0; i<=18; i++) {
                    float u = i/18f;
                    float ry = -H + (y+H)*u;
                    float swell = sin(PI*u);
                    float rx = ry*.19f*(1-split) + sign*split*(.16f+swell*(.95f+.16f*sin(ry*3+sign)));
                    float width = (.028f+.026f*flash)*swell*fade;
                    float back = rx - sign*split*swell*.58f;
                    if (i>0) {
                        // Light falls off into the translucent fabric between the two lips.
                        vertex(inner,py,.125f,ink(3,0)); vertex(px,py,.125f,ink(4,.70f*fade));
                        vertex(rx,ry,.125f,ink(5,.70f*fade)); vertex(back,ry,.125f,ink(3,0));
                        beam(px,py,.13f,rx,ry,.13f,w,width,fade);
                    }
                    px=rx; py=ry; w=width; inner=back;
                }
                float echo = smooth(5,9,t)*(1-smooth(9,14,t));
                float dx = sign*(.12f+.47f*split);
                beam(dx-.22f,-.89f,.14f,dx,.16f,.14f,0,.022f,echo);
                beam(dx,.16f,.14f,dx+.23f,1.22f,.14f,.022f,0,echo);
            }
            star(0,.025f,.25f,.33f*flash,flash);
        }
        for (int i=0;i<30;i++) {
            float v=noise(i*13+5), sign=(i%2==0 ? 1 : -1);
            float u=(t-3.5f-5*v-2*noise(i*73))/(7+7*noise(i+11));
            if (u<=0 || u>=1) continue;
            float a=sin(PI*u), d=1-(1-u)*(1-u);
            float y0=2.27f*v-1.1f, x0=.19f*y0;
            float sx=x0+sign*(.08f+d*(.53f+.93f*noise(17*i)));
            float sy=y0+d*(.38f*v-.045f)+u*.08f;
            beam(sx-sign*.48f*a,sy-(sy-y0)*.28f,.17f,sx,sy,.17f,0,.011f*a,a);
            if (i%3!=0) star(sx,sy,.19f,(.05f+.064f*noise(3*i))*a,a);
        }
    }
}
