#version 330
// Observatory. SI units in a miniature orrery, with a stationary ODS camera.
uniform float phase;
out vec4 frag;
const float PI=3.14159265359;
const float TAU=6.28318530718;
const vec3 mint=vec3(.17,.88,1.0);
const vec3 amber=vec3(1.,.49,.156);
const vec3 sun=vec3(-.536,.243,.808);
float sat(float a) {return clamp(a,0.,1.);}
float hash(vec3 p){
    p=fract(p*vec3(.1031,.1030,.0973));
    p+=dot(p,p.yxz+33.33);
    return fract((p.x+p.y)*p.z);
}
float value(vec3 p){
    vec3 cell=floor(p), uv=fract(p);
    uv=uv*uv*(3.-2.*uv);
    return mix(mix(mix(hash(cell),hash(cell+vec3(1,0,0)),uv.x),
                   mix(hash(cell+vec3(0,1,0)),hash(cell+vec3(1,1,0)),uv.x),uv.y),
               mix(mix(hash(cell+vec3(0,0,1)),hash(cell+vec3(1,0,1)),uv.x),
                   mix(hash(cell+vec3(0,1,1)),hash(cell+vec3(1,1,1)),uv.x),uv.y),uv.z);
}
float nebula(vec3 p) {
    float n=0., a=.54;
    for(int j=0;j<6;j++){
        n+=a*value(p);
        p=p.yzx*2.02+vec3(5.15,1.25,.94);
        a*=.48;
    }
    return n;
}
vec3 polar(float yaw,float pitch){
    return vec3(sin(yaw)*cos(pitch),sin(pitch),cos(yaw)*cos(pitch));
}
vec3 stars(vec3 d,float density,float chance,float intensity){
    vec3 u=d*density;
    vec3 index=floor(u);
    float h=hash(index);
    if(h<chance) return vec3(0.);
    vec3 center=.24+.52*vec3(hash(index+3.),hash(index+7.),hash(index+23.));
    float radius=length(fract(u)-center)/density;
    float hot=hash(index+5.);
    float gain=exp(-155000.*radius*radius)+.06*exp(-12200.*radius*radius);
    return mix(vec3(.5,.78,1.),vec3(1.,.75,.45),hot)*gain*intensity*(.07+pow(hot,8.));
}
vec3 sky(vec3 d){
    float f=nebula(d*3.+2.);
    float clouds=nebula(d*11.+vec3(3.,f*3.,0.));
    float h=abs(dot(d,normalize(vec3(-.38,.91,.25)))+.23*(f-.5));
    float band=exp(-h*4.1);
    vec3 c=vec3(.0006,.002,.0055);
    vec3 dust=mix(vec3(.012,.17,.27),vec3(.48,.16,.068),smoothstep(.42,.82,f));
    c+=dust*band*pow(clouds*1.37,4.)*(.38+f);
    c+=vec3(.24,.32,.38)*pow(band,4.)*pow(f*clouds*2.,4.);
    c+=stars(d,49.,.977,3.6)+stars(d,89.,.931,.92)+stars(d,145.,.929,.42);
    float sep=length(sun-d);
    c+=vec3(1.0,.61,.28)*(.004/(sep*sep+.0008)+3.9*exp(-sep*47.));
    c+=vec3(3.6,2.65,1.8)*(1.-smoothstep(.015,.023,sep));
    return c;
}
float sphere(vec3 ro,vec3 d,vec3 center,float r){
    vec3 oc=ro-center;
    float b=dot(oc,d),dis=b*b-dot(oc,oc)+r*r;
    return dis>0. ? -b-sqrt(dis) : 1e5;
}
float belt(float q){
    float w= .46+.14*sin(127.*q)+.12*sin(63.*q)+.18*sin(239.*q)+.08*sin(430.*q);
    w*=smoothstep(1.145,1.23,q)*(1.-smoothstep(1.81,1.90,q));
    w*=1.-.92*smoothstep(1.5,1.514,q)*(1.-smoothstep(1.55,1.56,q));
    return sat(w);
}
void planet(inout vec3 color,inout float depth,vec3 ro,vec3 rd,vec3 origin,float r,
            vec3 base,vec3 high,vec3 axis,float spin,bool rings){
    float t=sphere(ro,rd,origin,r);
    float radial=length(cross(rd,origin-ro))/r;
    if(dot(rd,origin-ro)<0. || radial>2.1) return;
    float atm=exp(-39.*abs(radial-1.))*.41*sat(dot(rd,sun)+.77);
    color+=atm*base;
    if(t<depth){
        vec3 pos=ro+t*rd-origin;
        vec3 n=pos/r;
        vec3 v=cos(spin)*n+sin(spin)*cross(axis,n)+(1.-cos(spin))*dot(axis,n)*axis;
        float lat=dot(n,axis);
        float k=nebula(v*6.);
        float band=lat+(.014+.045*k)*sin(n.y*7.+k*12.)+.025*nebula(v*32.);
        float big=nebula(v*3.+vec3(band,band*31.,0.));
        float fine=value(v*10.+band*126.);
        float a=sat(.11+big*.69+fine*.34+.09*sin(band*74.));
        vec3 albedo=mix(base,high,smoothstep(.18,.91,a))*(.28+1.25*k);
        float light=sat(dot(n,sun));
        if(rings){
            float t2=-dot(pos,axis)/dot(sun,axis);
            if(t2>0.) light*=1.-.8*belt(length(pos+sun*t2)/r);
        }
        float rim=pow(1.-sat(dot(-rd,n)),3.);
        color=albedo*(.028+light*vec3(2.55,2.18,1.76));
        color+=high*rim*(.23+light*.87)+base*atm;
        depth=t;
    }
    if(rings){
        float u=dot(origin-ro,axis)/dot(rd,axis);
        if(u>0. && u<depth){
            vec3 point=ro+rd*u;
            float radius=length(point-origin)/r;
            float alpha=belt(radius);
            if(alpha>0.001) {
                float shade=sphere(point,sun,origin,r)<1e4?.14:1.;
                vec3 dust=mix(vec3(.55,.21,.08),vec3(1.,.81,.56),alpha)*(1.+.42*sin(radius*157.));
                color=mix(color,dust*shade,alpha);
            }
        }
    }
}
void satellite(inout vec3 color, inout float depth,vec3 ro,vec3 d,vec3 center,float r,vec3 metal){
    float t=sphere(ro,d,center,r);
    if(t>=depth || t<=0.) return;
    vec3 n=normalize(ro+d*t-center), reflection=reflect(d,n);
    float a=dot(n,normalize(vec3(.12,1.,.4)));
    float glint=pow(sat(dot(reflection,sun)),64.);
    float e=sat(dot(n,sun));
    float rim=pow(1.-sat(dot(n,-d)),2.);
    vec3 c=metal*(.037+1.2*e)*(.24+.83*e)+vec3(5.,3.,1.6)*glint;
    c+=metal*rim*.8;
    c+=vec3(.4,.94,1.)*pow(sat(dot(reflection,normalize(vec3(0.,.3,1.)))),10.);
    c+=vec3(1.,.88,.7)*(.65*exp(-900.*a*a));
    color=c;
    depth=t;
}
float line(float x,float width){return 1.-smoothstep(width,width+.013,abs(x));}
void deck(inout vec3 color,inout float depth, vec3 ro, vec3 d){
    if(d.y>-.02) return;
    float u=(-1.92-ro.y)/d.y;
    if(u>depth) return;
    vec3 pos=ro+d*u;
    vec2 p=pos.xz;
    float r=length(p);
    if(r>8.2) return;
    float theta=atan(p.x,p.y);
    float delta=abs(fract(theta/TAU*72.+.5)-.5);
    float arc=abs(fract(theta/TAU*12.+.5)-.5);
    float key=abs(fract(theta/TAU*4.+.5)-.5);
    vec3 c=mix(vec3(.003,.008,.018),vec3(.03,.064,.086),smoothstep(.4,8.2,r));
    c+=vec3(.044,.085,.11)*pow(sat(dot(normalize(vec3(p.x,0.,p.y)),sun)),16.);
    c*=.75+.28*value(pos*12.)+.1*value(pos*129.);
    c*=.6+.4*smoothstep(.007,.014,arc);
    c+=mint*(line(r-7.75,.023)*1.28+line(r-7.49,.014)*.18+line(r-3.37,.017)*.25);
    c+=vec3(.14,.26,.3)*line(r-5.14,.016);
    if(r>6.63 && r<7.37){
        c+=mint*float(delta<.042 && r>(arc<.043?6.71:7.1))*.68;
        if(key<.031 && abs((r-6.75)-key*13.)<.045) c+=amber*2.9;
    }
    c+=amber*line(r-8.10,.038)*(.6+.4*step(.038,arc));
    color=c;
    depth=u;
}
vec3 render(vec2 pixel){
    // Framebuffer rows go straight to the encoder, top row first.
    vec2 uv=pixel/vec2(1920.,960.);
    float eye=uv.x>=1.?1.:-1.;
    float angle=(fract(uv.x)-.5)*TAU,elevation=(.5-uv.y)*PI;
    vec3 d=polar(angle,elevation);
    vec3 ro=vec3(cos(angle),0.,-sin(angle))*.032*eye*smoothstep(0.,.25,cos(elevation));
    vec3 c=sky(d);
    float depth=1e4;
    planet(c,depth,ro,d,polar(.16,.083)*21.,6.65,vec3(.018,.19,.278),vec3(.5,.84,.88),
           normalize(vec3(-.37,.91,-.125)),phase,true);
    planet(c,depth,ro,d,polar(-1.57,.125)*16.,3.85,vec3(.26,.065,.027),vec3(1.,.56,.23),
           normalize(vec3(.52,.73,-.15)),phase,false);
    planet(c,depth,ro,d,polar(1.71,.25)*23.,6.5,vec3(.32,.105,.085),vec3(.96,.73,.45),
           normalize(vec3(-.4,.67,.41)),phase,false);
    planet(c,depth,ro,d,polar(3.1,-.12)*25.,8.7,vec3(.048,.068,.26),vec3(.58,.69,1.),
           normalize(vec3(-.19,.94,.33)),phase,true);
    for(int j=0;j<6;j++){
        float a=float(j)*TAU/6.;
        float b=a+.38*sin(phase+a)-.33;
        satellite(c,depth,ro,d,polar(b,.15*sin(phase+a)-.05)*4.2,.135+.04*cos(a),mix(amber,mint,step(.5,fract(float(j)*.5))));
        satellite(c,depth,ro,d,polar(a+.7*cos(phase+a),.36+.12*sin(phase*2.+a))*6.7,.1,mint);
    }
    deck(c,depth,ro,d);
    c=(c*(2.51*c+.03))/(c*(2.43*c+.59)+.14);
    c=pow(clamp(c,0.,1.),vec3(1./2.2));
    return c;
}
void main() {
    // Rotated grid supersampling for the thin planetary rings and compass marks.
    vec2 p=gl_FragCoord.xy;
    vec3 rgb=render(p+vec2(-.375,-.125))+render(p+vec2(.125,-.375))
            +render(p+vec2(.375,.125))+render(p+vec2(-.125,.375));
    frag=vec4(rgb*.25,1.);
}
