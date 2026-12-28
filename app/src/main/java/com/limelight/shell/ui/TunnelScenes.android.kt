package com.limelight.shell.ui

/**
 * The GLSL (ES 3.00) of the launch tunnels, one scene each inside the same timeline, and of the dust that flies in them: the maths of the
 * prototype the owner approved (`build/loader-proto`, 2026-12-28), unchanged. A scene writes its picture and, where something solid stands
 * in the way of the dust, its depth. [TunnelRenderer] draws them.
 *
 * Two things must move together: a scene's speed and bends, and `place()` in [DUST_VERTEX], which puts a particle through the same mapping.
 */
internal object TunnelScenes {
    private const val HEAD = "#version 300 es\nprecision highp float;\nprecision highp int;\n"

    /** A triangle over the whole target. */
    const val FULL_VERTEX = "#version 300 es\nvoid main() { gl_Position = vec4(vec2(gl_VertexID & 1, gl_VertexID >> 1) * 4. - 1., 0., 1.); }"

    /** The tunnel's picture over the full resolution. */
    const val COPY_FRAGMENT = "#version 300 es\nprecision highp float;\nuniform sampler2D uPicture;\nuniform vec2 uSize;\nout vec4 outColor;\n" +
        "void main() { outColor = texture(uPicture, gl_FragCoord.xy / uSize); }"

    val DUST_VERTEX: String get() = HEAD + DUST_PLACE
    val DUST_FRAGMENT: String get() = HEAD + DUST_LIGHT

    /** The fragment shader of [tunnel]. */
    fun fragment(tunnel: LaunchTunnel): String = HEAD + COMMON + HELPERS + VIGNETTE + when (tunnel) {
        LaunchTunnel.CLASSIC -> CLASSIC
        LaunchTunnel.GATES -> KIT + GATES + FRAME
        LaunchTunnel.HONEYCOMB -> KIT + HONEYCOMB + FRAME
        LaunchTunnel.COASTER -> KIT + COASTER + FRAME
        LaunchTunnel.EQUALIZER -> KIT + EQUALIZER + FRAME
        LaunchTunnel.SPIRAL -> KIT + SPIRAL + FRAME
    }

    /** What every scene is told: the timeline and the colours of the side ([TunnelColours]). */
    private const val COMMON = """
uniform vec2 uResolution; uniform float uTime,uProgress,uOpening,uTravel;
uniform vec3 uGround,uAccent,uBody,uDeep; uniform vec3 P0,P1,P2,P3,PW;
layout(location=0) out vec4 outColor;layout(location=1) out vec4 outDepth;
"""

    /** The classic tunnel's constants and hash. */
    private const val HELPERS = """
const vec2 uCenter = vec2(.5, .5);
const float uDepth = .28;
const float uThroat = .045;
const float uWallGain = .62;
const float uSpokes = 44.;
const float uBandFrequency = 5.2;
const float uSwirl = .22;
const float uVelocity = .9;
const float uAcceleration = 2.6;
const float uStreakLength = .78;
const float uAberration = .0016;
const float uOpeningAcceleration = 5.5;
const float uCloudDensity = .48;

float hash(float n) { return fract(sin(n * 127.1 + 311.7) * 43758.5453); }
float segment(vec2 p, vec2 a, vec2 b) {
    vec2 ab = b - a;
    return length(p - a - ab * clamp(dot(p - a, ab) / max(dot(ab, ab), .000001), 0., 1.));
}
"""

    /** Noise, the palette in turn, and the bends the scenes share. */
    private const val KIT = """
#define TAU 6.2831853
float h21(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
vec3 h13(float n){return fract(sin(vec3(n*127.1+311.7,n*269.5+183.3,n*419.2+71.9))*43758.5453);}
float h31(vec3 p){p=fract(p*.1031);p+=dot(p,p.zyx+31.32);return fract((p.x+p.y)*p.z);}
vec2 gC=vec2(0.);float gD=99.;
float calm(){return 1.-smoothstep(.0,.42,clamp(uOpening,0.,1.));}
mat2 rot(float a){float c=cos(a),s=sin(a);return mat2(c,-s,s,c);}
float vn(vec3 p){vec3 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
 return mix(mix(mix(h31(i),h31(i+vec3(1,0,0)),f.x),mix(h31(i+vec3(0,1,0)),h31(i+vec3(1,1,0)),f.x),f.y),
            mix(mix(h31(i+vec3(0,0,1)),h31(i+vec3(1,0,1)),f.x),mix(h31(i+vec3(0,1,1)),h31(i+vec3(1,1,1)),f.x),f.y),f.z);}
float vn2(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
 return mix(mix(h21(i),h21(i+vec2(1,0)),f.x),mix(h21(i+vec2(0,1)),h21(i+vec2(1,1)),f.x),f.y);}
/* The platform's colours in turn; every fifth is nearly white */
vec3 pal(float k){k=mod(floor(k),5.);return k<1.?P1:k<2.?P2:k<3.?P1:k<4.?P3:PW;}
/* The same for solid things: white alone would look grey */
vec3 sol(float k){vec3 c=pal(k);return mod(floor(k),5.)>3.5?mix(P1,PW,.42):c;}
vec2 path(float z){return calm()*vec2(sin(z*.23)+.5*sin(z*.11+1.3),cos(z*.19)+.4*sin(z*.13))*.9;}
/* A tube that winds: the wall's depth is .5/r, its middle moves off the screen's */
vec2 windOf(float T,float k){return calm()*vec2(sin(T*.31)+.5*sin(T*.17+2.),cos(T*.24)+.4*sin(T*.13))*k;}
vec2 wind(vec2 s,float T,float k){vec2 w=windOf(T,k);gC=vec2(0.);for(int i=0;i<4;i++)gC=-w*exp(-length(gC)*3.2);return s+w*exp(-length(s)*3.2);}
"""

    /** One vignette on every screen shape, and the black far end that grows with the exit. */
    private const val VIGNETTE = """
/* The far end is black and grows as the exit begins: the flight ends in the dark and the stream opens out of it */
float blackEnd(vec2 s,vec2 c,float o){float g=smoothstep(.2,.85,o),r=length(s-c);return smoothstep(.030+.10*g,.125+.15*g,r);}
float vignette(vec2 raw,float aspect){float e=length(raw/vec2(aspect*.5,.5));float q=smoothstep(.55,1.40,e);return 1.-.94*q*(.45+.55*q);}
"""

    /** The timeline around `scene()`: exit zoom and iris, the travel's integral, edge light, grain and tone curve. */
    private const val FRAME = """
void main(){
 vec2 fc=gl_FragCoord.xy;fc.y=uResolution.y-fc.y;vec2 uv=fc/uResolution;float aspect=uResolution.x/uResolution.y;
 vec2 raw=(uv-.5)*vec2(aspect,1.),s=raw;float o=clamp(uOpening,0.,1.);
 float iris=clamp((o-.66)/.28,0.,1.);iris=iris*iris*iris*(iris*(iris*6.-15.)+10.);
 float ap=mix(-.161,length(vec2(aspect,1.))*.5+.165,iris),opacity=smoothstep(ap-.16,ap+.16,length(raw));
 if(o>=1.||opacity<=0.){outColor=vec4(0.);outDepth=vec4(1.);return;}
 float zp=clamp((o-.1)/.9,0.,1.);s/=1.+10.*zp*zp;
 float k=3.2,travel=uTravel+2.2*((.9+uProgress*uProgress*2.6)*o+3.*5.5*(1.-(1.+k*o)*exp(-k*o))/(k*k));
 vec3 c=scene(s,travel,uTime,o);
 c*=blackEnd(s,gC,o);
 float edge=smoothstep(.28,.93,length(raw)),ea=atan(raw.y,raw.x);
 c+=(P1*pow(.5+.5*sin(ea*2.-uTime*.72),6.)+P3*.5*pow(.5+.5*cos(ea*3.+uTime*.43+1.2),8.))*edge*.13*(1.-smoothstep(.25,.7,o));
 c*=vignette(raw,aspect);
 /* The background steps back behind the title and the stage, never the text */
 vec2 tx=vec2(raw.x/.46,(raw.y-.33)/.15);c*=1.-.5*exp(-dot(tx,tx)*dot(tx,tx))*(1.-smoothstep(0.,.34,o));
 c+=vec3((hash(dot(fc,vec2(1.,31.)))-.5)*.002);
 c=pow(max(vec3(0.),1.-exp(-c*1.55)),vec3(1.12));
 outColor=vec4(c*opacity,opacity);outDepth=vec4(min(gD/26.,1.));}
"""

    /** DELOS's first tunnel, brighter and with finer grooves. */
    private const val CLASSIC = """
vec4 today(vec2 fragCoord) {
    vec2 uv = fragCoord / uResolution;
    float aspect = uResolution.x / uResolution.y;
    vec2 screen = (uv - uCenter) * vec2(aspect, 1.);
    float o = clamp(uOpening, 0., 1.);
    // Revealed pixels skip all 48 streak/cloud iterations. There is no stream child shader.
    if (o >= 1.) return vec4(0.);
    float iris = clamp((o - .66) /
        .28, 0., 1.);
    iris = iris * iris * iris * (iris * (iris * 6. - 15.) + 10.);
    float apertureRadius = mix(-.161,
        length(vec2(aspect, 1.)) * .5 + .165, iris);
    float opacity = smoothstep(apertureRadius - .16,
        apertureRadius + .16, length(screen));
    if (opacity <= 0.) return vec4(0.);

    // Pure accelerating tunnel zoom; no spring or stream deformation belongs here.
    float zoomPhase = clamp((o - .10) /
        (1. - .10), 0., 1.);
    float expansion = zoomPhase * zoomPhase;
    float zoom = 1. + (11. - 1.) * expansion;
    screen /= zoom;
    float baseSpeed = uVelocity + uProgress * uProgress * uAcceleration;
    float k = 3.2;
    float t = uTime;
    // Integrated exponential acceleration/deceleration, continuous at exit takeover.
    float arrivalSeconds = 2.2;
    float travel = uTravel + arrivalSeconds *
        (baseSpeed * o + 3. * uOpeningAcceleration * (1. - (1. + k * o) * exp(-k * o)) / (k * k));

    vec2 q = screen * (1. + 1.15 * vec2(screen.y * screen.y, screen.x * screen.x));
    float theta = atan(abs(q.y), abs(q.x) + .000001);
    float r = length(q);
    float depth = uDepth / (r + .065);
    float wall = smoothstep(uThroat, .14, r) * (1. - smoothstep(1.12, 1.75, r));
    float turn = sin(depth * .8 + travel * .30) * uSwirl;
    float groove = .5 + .5 * cos(theta * uSpokes + turn + sin(depth * 1.7) * .55);
    float ribs = pow(max(groove, 0.), 32.);
    float wave = .5 + .5 * cos(depth * uBandFrequency + travel * 3.4);
    float bands = pow(max(wave, 0.), 12.);
    float glow = .035 + .14 * groove + .28 * bands;
    vec3 tint = mix(uDeep, uBody, .5 + .5 * cos(theta * 2.));
    vec3 color = uGround * .16 + tint * wall * glow * uWallGain * 2.6;
    color += uBody * wall * ribs * (.30 + .50 * uProgress); float fine = pow(.5 + .5 * cos(theta * uSpokes * 3. + turn * 2.), 24.), rings = pow(.5 + .5 * cos(depth * 34. + travel * 22.), 18.) * smoothstep(.10, .5, r); color += mix(uDeep, uBody, .6) * wall * (fine * .11 + rings * .13 + fine * rings * .8); float run = pow(.5 + .5 * sin(depth * 1.1 + travel * 2.2 + floor(theta * uSpokes / 6.2831853 + .5) * 2.4), 14.); color += mix(uBody, uAccent, .35) * wall * ribs * run * 1.5;
    color += uAccent * wall * pow(max(.5 + .5 * cos(depth * uBandFrequency + travel * 3.4 + .24), 0.), 28.) * .55;
    color += uDeep * exp(-r * 4.) * .08;

    vec2 mirrored = vec2(abs(q.x), q.y);
    for (int i = 0; i < 24; i++) {
        float fi = float(i);
        float angle = hash(fi + 1.) * 6.2831853;
        vec2 direction = vec2(abs(cos(angle)), sin(angle));
        float z = fract(hash(fi + 19.) + travel * (.12 + hash(fi + 53.) * .10));
        float radius = .045 + pow(z, 2.8) * 2.1;
        float tail = radius * (.06 + uProgress * uProgress * uStreakLength + o * 1.1);
        vec2 a = direction * radius, b = direction * (radius + tail);
        float width = .0005 + radius * .0008;
        float d = segment(mirrored, a, b);
        float core = exp(-d * d / (width * width));
        float bloom = exp(-d * 125.) * .07;
        // The prototype's fine streak accent, not RGB separation of the stream.
        float split = exp(-pow(segment(mirrored + vec2(uAberration * radius, 0.), a, b) / (width * .8), 2.));
        vec3 streak = mod(fi, 6.) < 1. ? uAccent : (mod(fi, 6.) > 4. ? uDeep : uBody);
        float gain = 1.7 * smoothstep(.04, .16, radius) * (1. - smoothstep(1.8, 4., radius)) * (.45 + .8 * uProgress);
        color += (streak * (core + bloom) + vec3(.08, .015, .16) * split) * gain;
    }

    // Unzoomed viewport-periphery light, before cloud occlusion.
    vec2 framePoint = (uv - uCenter) * vec2(aspect, 1.);
    float edge = smoothstep(.28, .93, length(framePoint));
    float edgeAngle = atan(framePoint.y, framePoint.x);
    float sweep = pow(.5 + .5 * sin(edgeAngle * 2. - t * .72), 6.);
    float counter = pow(.5 + .5 * cos(edgeAngle * 3. + t * .43 + 1.2), 8.);
    color += (uBody * sweep + uDeep * counter + uAccent * counter * .18) * edge * .16;

    for (int j = 0; j < 24; j++) {
        // Independent seeds, one jittered angular stratum per puff; deliberately not mirrored.
        float f = float(j), seed = hash(f + 231.), layer = mod(f, 3.);
        float z = fract(hash(f + 87.) + travel * .04 * (.6 + layer * .22));
        float angle = (f + hash(f + 141.)) * 6.2831853 / 24.;
        float radius = .13 + pow(z, 1.6) * (1.05 + layer * .10);
        vec2 center = vec2(cos(angle), sin(angle)) * radius;
        float size = (.025 + pow(z, 1.8) * .19) * (.70 + layer * .45);
        vec2 local = (q - center) / vec2(size * (1.5 + seed * .8), size * (.7 + seed * .35));
        if (dot(local, local) > 12.) continue;
        local.x += .22 * sin(local.y * 2.6 + seed * 11.) + .10 * cos(local.y * 4.1 - seed * 7.);
        float body = exp(-dot(local, local) * 1.35);
        vec2 lobe = local - vec2(.65, -.24);
        body += .55 * exp(-dot(lobe, lobe) * 2.1);
        lobe = local + vec2(.55, .28);
        body += .38 * exp(-dot(lobe, lobe) * 2.4);
        float detail = .72 + .28 * sin(local.x * 7.3 + sin(local.y * 6.2 + seed * 13.) + t * .14);
        float billow = (.52 + .48 * sin(local.x * 3.1 + sin(local.y * 3.5 + seed * 9.) + seed * 17.)) * detail;
        float pulse = pow(max(0., sin(t * (1.35 + seed * .55) + seed * 31.)), 5.);
        float envelope = pow(max(0., sin(z * 3.14159265)), 1.5);
        float density = body * billow * envelope;
        vec3 shadow = mix(uGround * .075, uDeep * .012, seed);
        float veil = clamp(density * .20 * (1.35 + pulse * .11), 0., .91);
        color = mix(color, shadow, veil);
        float rim = exp(-pow((body - .32) * 7., 2.)) * billow * envelope;
        color += mix(uDeep, uBody, seed) * rim * .028 * (.5 + .5 * pulse);
    }

    color *= blackEnd(screen, vec2(0.), o); color *= vignette((uv - uCenter) * vec2(aspect, 1.), aspect); float throat = 0.;
    color *= 1. - throat * .94;
    vec2 tx = vec2((uv.x - .5) * aspect / .46, (uv.y - .83) / .15); color *= 1. - .5 * exp(-dot(tx, tx) * dot(tx, tx)) * (1. - smoothstep(0., .34, o));
    // WebGL gl_FragCoord was bottom-up; preserve its grain seed without flipping the tunnel.
    vec2 grainCoord = vec2(fragCoord.x, uResolution.y - fragCoord.y);
    color += vec3((hash(dot(grainCoord, vec2(1., 31.))) - .5) * .002);
    color = pow(max(vec3(0.), 1. - exp(-color * 1.55)), vec3(1.12));
    return vec4(vec3(color * opacity), opacity);
}
void main() { outColor = today(vec2(gl_FragCoord.x, uResolution.y - gl_FragCoord.y)); outDepth = vec4(1.); }
"""

    /** Divided rings of light in bends. */
    private const val GATES = """
float gate(vec2 p,float id){float g=TAU/3.,a=abs(mod(atan(p.y,p.x)+id*.5,g)-g*.5),h=.80;return a<h?abs(length(p)-1.05):length(length(p)*vec2(cos(a),sin(a))-1.05*vec2(cos(h),sin(h)));}
vec3 scene(vec2 s,float travel,float t,float o){
 float T=travel*1.5,f=fract(T),b=floor(T);vec2 cam=path(T),look=(path(T+5.)-cam)/5.;
 vec3 c=P0*(.05+.45*exp(-length(s)*3.));gC=(path(T+15.)-cam-look*15.)*.42/15.;
 for(int i=0;i<20;i++){float n=float(i)+1.-f+.02,id=b+float(i);
  vec2 ce=(path(T+n)-cam-look*n)*.42/n;float sc=.95/n;vec2 p=rot(.42*sin(id*.19)-.34*sin(T*.19))*(s-ce)/sc;
  float d=gate(p,id)*sc,w=.0011+.0105*sc;
  float light=.45+1.2*pow(.5+.5*sin(id*.8-t*2.6),4.);
  float fade=smoothstep(20.,8.,n)*smoothstep(.25,.75,n);
  float d2=abs(d-.055*sc);
  /* Detail: a scale of fine ticks inside, a thin dashed ring outside that turns the other way, lights at the ends */
  float pr=length(p),pa=atan(p.y,p.x),px=.0011/sc,dt=smoothstep(.35,.9,sc);
  float tk=abs(fract((pa+id*.5+t*.10)*96./TAU)-.5),big=step(.5,abs(fract((pa+id*.5+t*.10)*12./TAU)-.5)*2.-.40);
  c+=pal(id+1.)*smoothstep(.17+px*8.,.17,.5-tk)*smoothstep(.93+.03*big+px,.93+.03*big,pr)*smoothstep(.89-px,.89,pr)*(.30+.5*big)*fade*dt*smoothstep(.05,.75,n);
  float da=smoothstep(.30,.24,abs(fract((pa-id*.8-t*.16)*18./TAU)-.5)),l3=abs(pr-1.21);
  c+=pal(id+2.)*exp(-l3*l3/(.00003+px*px*1.6))*da*.50*fade;
  if(d<w*1.2)gD=min(gD,n);
  c+=pal(id)*(exp(-d*d/(w*w))*1.5+exp(-d2*d2/(w*w*.12))*.45+exp(-d/(.012+.09*sc))*.26)*light*fade;}return c;}
"""

    /** Walls of hexagonal tiles that light up in waves. */
    private const val HONEYCOMB = """
vec3 scene(vec2 s,float T,float t,float o){
 s=wind(s,T,.15);
 float r=length(s),N=16.,z=.5/(r+.012),u=atan(s.y,s.x)/TAU*N+T*.12,v=(z+T*1.15)*N/3.14159;
 vec2 p=vec2(u,v*.55),rep=vec2(1.,1.7320508),h=rep*.5;vec2 a=mod(p,rep)-h,b=mod(p-h,rep)-h;vec2 g=dot(a,a)<dot(b,b)?a:b,id=p-g;
 id.x=mod(floor(id.x*2.+.5),N*2.);id.y=floor(id.y/.8660254+.5);
 vec2 q=abs(g);float e=.5-max(dot(q,vec2(.5,.8660254)),q.x);
 float aa=clamp(.012+.0045/(r*r+.004),.0,.5),rn=h21(id*.137+3.),rn2=h21(id*.071+9.);
 float wave=pow(.5+.5*sin(id.y*.23-t*1.5+rn*1.6),7.),blink=pow(.5+.5*sin(t*(.5+rn2*1.4)+rn*40.),10.);
 vec3 K=sol(rn2*5.);float on=step(.34,rn)*(wave*1.3+blink*.55);float dt=smoothstep(.34,.02,aa);
 float bevel=smoothstep(0.,.22,e),face=smoothstep(.02,.05+aa,e);
 float lightside=.5+.5*dot(normalize(g+.0001),normalize(vec2(-.4,.9)));
 vec3 c=P0*(.08+.17*rn*bevel)+mix(P0,P1,.35)*(1.-bevel)*lightside*.28;
 c+=K*on*face*(.18+.62*smoothstep(.5,.0,e)*.7+.25*bevel);
 c+=mix(P1,P2,wave)*exp(-pow(e/(.016+aa*.35),2.))*(.26+.85*wave);
 float in1=exp(-pow((e-.115)/(.007+aa*.3),2.)),in2=exp(-pow((e-.17)/(.005+aa*.3),2.))*step(.5,h21(vec2(floor(atan(g.y,g.x)*3.8197+.5),rn*50.)));
 c+=mix(K,PW,.35)*(in1*(.14+.55*on)+in2*(.10+.45*on))*dt;
 float stud=length(vec2(e-.065,fract(atan(g.y,g.x)*.9549297+.5)-.5)*vec2(1.,.45));c+=mix(P1,PW,.5)*smoothstep(.022+aa*.5,.012,stud)*(.35+on)*dt;
 float brushed=vn2(vec2(g.x*70.+rn*99.,g.y*5.));c*=1.+(brushed-.5)*.35*face*dt;
 float gl=pow(max(0.,1.-abs(dot(g,vec2(.6,.8))-.32*sin(t*.5+rn*20.+T*.3))*7.),3.);c+=mix(P1,PW,.4)*gl*face*.16*dt;
 float fog=smoothstep(.05,.42,r);c*=mix(1.,fog,calm());
 return c;}
"""

    /** A ride through rings of small lights, thrown from side to side. */
    private const val COASTER = """
vec2 track(float z){return calm()*vec2(sin(z*.115)*1.9+sin(z*.047)*2.4,cos(z*.09)*1.25+sin(z*.061)*1.4);}
vec3 scene(vec2 s,float travel,float t,float o){
 float T=travel*4.2,f=fract(T),b=floor(T);vec2 cam=track(T),look=(track(T+7.)-cam)/7.;
 s=rot((track(T+9.).x-cam.x)*.055)*s;
 vec3 c=P0*(.05+.35*exp(-length(s)*2.5));gC=(track(T+24.)-cam-look*24.)/24.;
 for(int i=0;i<34;i++){float n=float(i)+1.-f+.05,id=b+float(i);vec2 ce=track(T+n)-cam-look*n;
  float Z=n*.62;vec2 p=s*Z-ce*.62;float rr=length(p);if(abs(rr-1.05)>.35+.02*Z)continue;
  float dn=mod(atan(p.y,p.x)-1.5708+TAU*.5,TAU)-TAU*.5;float M=30.,an=atan(p.y,p.x)/TAU*M+mod(id,2.)*.5,k=floor(an+.5),da=(an-k)/M*TAU*rr;
  float d=length(vec2(rr-1.05,da));float hue=h21(vec2(mod(k,M),floor(id/6.)));
  float run=pow(.5+.5*sin(id*.32-t*3.2+hue*1.2),5.);float w=.017+.0014*Z;
  float fade=smoothstep(34.,14.,n)*smoothstep(.2,.9,n);bool big=mod(id,6.)<1.;
  vec3 K=big?mix(P2,PW,.25):pal(hue*4.);
  c+=K*(exp(-d*d/(w*w))*2.1+exp(-d/(w*3.2))*.5)*(.35+1.15*run)*fade;
  float lr=abs(rr-1.05),wr=.010+.0014*Z;
  c+=mix(P1,PW,.25)*exp(-lr*lr/(wr*wr))*smoothstep(.42,.36,abs(dn))*(.35+.9*run)*fade;
  float q2=length(vec2(rr-1.05,(abs(dn)-.40)*rr));c+=mix(P2,PW,.35)*(exp(-q2*q2/(wr*wr*5.))*1.9+exp(-q2*22.)*.30)*fade;
  float m2=60.,a2=(atan(p.y,p.x)/TAU*m2),d5=length(vec2(rr-1.17,(fract(a2)-.5)/m2*TAU*rr));c+=pal(id*.5+1.)*exp(-d5*d5/(wr*wr*.45))*.55*fade*smoothstep(20.,6.,n);
  if(big){float l=abs(rr-1.05);c+=K*(exp(-l*l/(w*w*.2))*.75+exp(-l/.05)*.18)*fade;}}
 return c;}
"""

    /** Rings of bars that jump like music. */
    private const val EQUALIZER = """
vec3 scene(vec2 s,float travel,float t,float o){
 float T=travel*2.0,f=fract(T),b=floor(T);vec2 cam=path(T*.7),look=(path(T*.7+4.)-cam)/4.;
 vec3 c=P0*(.05+.4*exp(-length(s)*3.));gC=(path(T*.7+12.)-cam-look*12.)*.42/18.;
 for(int i=0;i<22;i++){float n=float(i)+1.-f+.02,id=b+float(i);vec2 ce=(path(T*.7+n*.7)-cam-look*n*.7)*.42/n;
  float Z=n*.95;vec2 p=(s-ce)*Z;float r=length(p);if(r>1.75||r<.45)continue;
  float M=64.,an=atan(p.y,p.x)/TAU*M+id*.0,k=mod(floor(an),M),g=fract(an)-.5,x=k/M*TAU;
  float beat=pow(.5+.5*sin(id*.55-t*3.),3.);
  float len=.05+.42*pow(.5+.5*sin(x*3.+id*.45+t*1.7),2.)*(.35+.65*vn(vec3(cos(x)*3.,sin(x)*3.,id*.35+t*1.4)))+.14*beat;
  float R=1.16,wx=abs(g)/M*TAU*r,dy=max(max(R-len-r,r-R),0.),dx=max(wx-.026,0.),d=length(vec2(dx,dy));
  float px=.0011*Z;if(d<.004)gD=min(gD,n);float bar=smoothstep(px*2.+.003,0.,d),lev=clamp((R-r)/.5,0.,1.);
  vec3 K=mix(mix(P1,P3,smoothstep(0.,.45,lev)),P2,smoothstep(.40,.85,lev));
  float seg=.55+.45*smoothstep(.15,.32,abs(fract((R-r)*26.)-.5)*2.);
  float fade=smoothstep(22.,9.,n)*smoothstep(.25,.8,n);
  c+=(K*bar*seg*(.45+.95*beat)+K*exp(-d*24.)*.20+PW*bar*smoothstep(.035,.0,abs(r-(R-len)))*.9)*fade;
  float pk=R-len-.035-.05*pow(.5+.5*sin(x*5.+id*.9+t*.9),2.);c+=mix(P2,PW,.45)*smoothstep(px*2.+.004,0.,max(abs(r-pk)-.006,wx-.026))*1.1*fade;
  float sc2=abs(fract(an*.5)-.5)/M*2.*TAU*r;c+=mix(P1,PW,.3)*smoothstep(px*2.+.003,0.,max(abs(r-R-.075)-.014,sc2-.004))*.55*fade;
  float l=abs(r-R-.035);c+=mix(P1,PW,.3)*exp(-l*l/(.00012+px*px*4.))*.45*fade;}
 return c;}
"""

    /** Turns of light like a screw, thinner ones against them. */
    private const val SPIRAL = """
vec3 scene(vec2 s,float T,float t,float o){
 s=wind(s,T,.17);float r=length(s),u=atan(s.y,s.x)/TAU,z=.5/(r+.012),v=z+T*1.15,dz=.0024/(r*r+.0025);
 vec3 c=P0*(.10+.12*pow(.5+.5*cos(u*TAU*30.),6.));
 /* Three thick turns */
 float a=v*.55-u*3.+t*.10,k=floor(a),g=fract(a)-.5,aa=dz*.55;float turn=mod(k,3.);vec3 K=turn<1.?P1:turn<2.?P2:P3;
 float d=abs(g),band=smoothstep(.17+aa,.17,d);float run=pow(.5+.5*sin(v*.9-u*TAU+t*2.4),5.);
 float tube=sqrt(max(0.,1.-pow(d/.17,2.)));
 c=mix(c,mix(P0,K,.5)*(.10+.32*tube)+K*tube*tube*.18,band*.95);
 float dt=smoothstep(.30,.02,aa);
 c+=mix(K,PW,.35)*pow(.5+.5*cos(g*150.+sin(v*2.)*1.5),12.)*band*.20*dt*(.5+run);
 float al=u*3.+v*2.6;c+=K*pow(.5+.5*cos(al*TAU*1.0*4.),30.)*band*.26*dt;
 float st=length(vec2(d-.205,(fract(al*8.)-.5)*.12));c+=mix(K,PW,.5)*(smoothstep(.016+aa*.4,.008,st)*.9+exp(-st*60.)*.18)*dt*(.4+run);
 c+=mix(P1,P3,.5+.5*sin(v))*pow(.5+.5*cos(u*TAU*72.),18.)*(1.-band)*.075*(.4+run);
 float e=abs(d-.17);c+=K*(exp(-pow(e/(.016+aa*.5),2.))*1.35+exp(-e*15.)*.24)*(.55+.9*run);
 c+=mix(K,PW,.55)*exp(-pow((g+.05)/(.028+aa),2.))*band*(.25+1.1*run);
 /* The thin counter turns */
 float a2=v*.80+u*5.-t*.22,g2=abs(fract(a2)-.5),w2=.018+aa*.9;c+=mix(P2,PW,.2)*exp(-pow(g2/w2,2.))*(1.-band*.8)*.55*(.4+.8*pow(.5+.5*sin(v*1.7+t*1.5),4.));
 float fog=smoothstep(.04,.32,r);c*=mix(1.,fog,calm());
 return c;}
"""

    /** A particle is a fixed point of its tunnel; it takes the light and the depth around it from the scene's picture. */
    private const val DUST_PLACE = """
uniform vec2 uSize;uniform float uTime,uTravel,uProgress,uOpening,uPx;uniform vec4 uStream,uKinds;uniform vec3 uR;uniform sampler2D uScene,uDepth;uniform float uMode,uK;uniform vec3 P1,P2,P3,PW;
out vec2 q;out vec4 col;flat out float kind;flat out vec2 box;flat out float core,soft;
#define TAU 6.2831853
float H(float n){return fract(sin(n*127.1+311.7)*43758.5453);}
float calm(){return 1.-smoothstep(0.,.42,uOpening);}
vec2 path(float z){return calm()*vec2(sin(z*.23)+.5*sin(z*.11+1.3),cos(z*.19)+.4*sin(z*.13))*.9;}
vec2 track(float z){return calm()*vec2(sin(z*.115)*1.9+sin(z*.047)*2.4,cos(z*.09)*1.25+sin(z*.061)*1.4);}
float th0,rad,lane,layer;
vec2 dir2(float a){return vec2(cos(a),sin(a));}
/* The inverse of wind() in variants.js: where on the screen a point of the straight tube is seen */
vec2 bend(vec2 p,vec2 w){vec2 s=p;for(int i=0;i<12;i++)s=mix(s,p-w*exp(-length(s)*3.2),.6);return s;}
vec2 windOf(float tr,float k){return calm()*vec2(sin(tr*.31)+.5*sin(tr*.17+2.),cos(tr*.24)+.4*sin(tr*.13))*k;}
/* A tube that winds: the particle stands at rad between the tube's middle and its wall, both at the same depth */
vec2 tube(float a,float r,float tr,float k){vec2 w=windOf(tr,k),p=dir2(a)*max(r,0.),s=bend(p,w),m=(s+bend(-p,w))*.5;return mix(m,s,rad);}
/* Screen place (height 1) at depth n of a particle standing at v in the tunnel, after the travel tr */
vec2 place(float n,float v,float tr,float tm){float a=th0+uStream.z*v;
 if(uMode<.5)return tube(a-TAU*.12*tr/16.,.5/n-.012,tr,uK);
 if(uMode>6.5)return tube(TAU*(v*.55+tm*.10-th0)/3.,.5/n-.012,tr,uK);
 if(uMode>5.5)return tube(a,(.22+.13*layer)/n-.01,tr,.10+.045*layer);
 if(uMode>4.5){vec2 q=dir2(a)*max(.28/n-.065,0.)*rad,s=q;for(int i=0;i<12;i++)s=mix(s,q/(1.+1.15*vec2(s.y*s.y,s.x*s.x)),.6);return s;}
 float T=v-n;
 if(uMode<1.5){vec2 c=path(T),l=(path(T+5.)-c)/5.;return (path(v)-c-l*n)*.42/n+dir2(a-.34*sin(T*.19))*rad*.95/n;}
 if(uMode<2.5){vec2 c=path(T*.6),l=(path(T*.6+5.)-c)/5.;return (path(v*.6)-c-l*n*.6)*.36/n+dir2(a)*rad*.86/n;}
 if(uMode<3.5){vec2 c=path(T*.7),l=(path(T*.7+4.)-c)/4.;return (path(v*.7)-c-l*n*.7)*.42/n+dir2(a)*rad*1.05/n;}
 vec2 c=track(T),l=(track(T+7.)-c)/7.,s=(track(v)-c-l*n)/n+dir2(a)*rad*1.6/n;float b=-(track(T+9.).x-c.x)*.055;return mat2(cos(b),-sin(b),sin(b),cos(b))*s;}
/* The black far end of the scene (gC in variants.js) */
vec2 farEnd(float tr,float T){if(uMode<.5||uMode>6.5)return bend(vec2(0.),windOf(tr,uK));if(uMode>4.5)return vec2(0.);
 if(uMode<1.5){vec2 c=path(T),l=(path(T+5.)-c)/5.;return (path(T+15.)-c-l*15.)*.42/15.;}
 if(uMode<2.5){vec2 c=path(T*.6),l=(path(T*.6+5.)-c)/5.;return (path(T*.6+7.2)-c-l*7.2)*.36/12.;}
 if(uMode<3.5){vec2 c=path(T*.7),l=(path(T*.7+4.)-c)/4.;return (path(T*.7+12.)-c-l*12.)*.42/18.;}
 vec2 c=track(T),l=(track(T+7.)-c)/7.;return (track(T+24.)-c-l*24.)/24.;}
void main(){float i=float(gl_InstanceID);vec2 corner=vec2(gl_VertexID&1,gl_VertexID>>1)*2.-1.;
 float h1=H(i),h2=H(i+9000.),h3=H(i+18000.),h4=H(i+27000.),h5=H(i+36000.);lane=h4;
 layer=floor(fract(h3*57.3+h5*23.9)*6.);float rate=uMode<.5||uMode>6.5?1.15:uMode<1.5?1.5:uMode<2.5?2.3:uMode<3.5?2.:uMode<4.5?4.2:uMode<5.5?3.4/5.2:1.05-.05*layer,N=uMode<.5||uMode>5.5?7.:uMode<3.5?13.:uMode<4.5?26.:3.2,lens=uMode<.5||uMode>5.5?1.6:uMode>4.5?2.9:1.;
 float T=uTravel*rate,z=fract(h1+T/N),n=N*(1.-z)+.02;
 float o=clamp(uOpening,0.,1.),speed=(.9+uProgress*uProgress*2.6+16.5*o*exp(-3.2*o)*2.2)*rate;
 float g=(h2+h5+H(i+45000.)-1.5)*uStream.y;th0=uStream.x>.5?floor(h3*uStream.x)/uStream.x*TAU+g*1.5:h3*TAU;if(uMode>6.5)th0=floor(h3*3.)+(h4<.78?.5+(h2-.5)*.38:h5);rad=mix(uR.x,uR.y,h3*7.-floor(h3*7.)<.68?1.-.22*h4*h4:sqrt(h4));
 float zp=clamp((o-.1)/.9,0.,1.),zoom=1.+10.*zp*zp;
 /* The shutter: how far it flew while the frame was open. A line at speed, a point at rest */
 float dn=speed*.016,v=n+T;vec2 a=place(n,v,uTravel,uTime)*zoom,b=place(n+dn,v,uTravel-dn/rate,uTime-.016)*zoom,end=farEnd(uTravel,T);
 float k=h5;kind=k<uKinds.x?1.:k<uKinds.x+uKinds.y?2.:k<uKinds.x+uKinds.y+uKinds.z?3.:k<uKinds.x+uKinds.y+uKinds.z+uKinds.w?4.:0.;
 float near=smoothstep(0.,1.,z),size=(kind==0.?mix(.62,1.05,h2):kind==1.?mix(.95,1.75,h2*h2):kind==2.?mix(1.,1.6,h2):kind==3.?mix(1.1,1.7,h2):mix(1.2,2.2,h2))*clamp(1.15/pow(max(n,.05)*lens,.62),.30,2.1)*uR.z;
 /* A few are much larger. What is large on the screen is out of focus: soft, and its light spread over its area */
 float big=kind<1.5?1.+7.5*pow(fract(h2*91.7+h4*37.3+h1*13.1),5.):1.;size=min(size*big,17.);soft=kind<1.5?smoothstep(1.1,4.6,size):0.;
 float tw=.55+.45*sin(uTime*(1.+3.*h2)+h3*60.),flash=pow(max(0.,sin(uTime*(.5+.9*h2)+h3*80.)),18.);
 vec3 tint=h2<.34?P1:h2<.62?P2:h2<.80?P3:PW;vec3 c=kind==0.?mix(tint,PW,.62):kind==2.?mix(tint,PW,.75):kind==4.?tint:mix(tint,PW,.18);
 float light=kind==0.?.35+.75*tw:kind==1.?.55+.75*tw:kind==2.?.35+2.4*flash:kind==4.?.45+.75*tw:0.;
 float px=uSize.y,sp=max(size*uPx,.55);light*=min(1.,size*uPx/.55)*mix(1.,.46,soft)/pow(big,.16);
 vec2 dir=(a-b)*px;float len=length(dir);dir=len>.01?dir/len:vec2(1.,0.);len=min(len,px*.16);
 if(kind==2.)len*=.25;if(kind==4.)len*=.5;
 if(kind==3.){float turn=uTime*(2.+5.*h2)+h3*50.,face=abs(cos(turn));light=.18+2.1*pow(face,9.);float an=h3*TAU+uTime*(h2-.5)*1.6;dir=vec2(cos(an),sin(an));len=sp*mix(1.,4.5,abs(sin(turn*.7+1.)));}
 float reach=kind==2.?sp*(2.+9.*flash):sp*2.6;box=vec2(len*.5+reach,reach);core=sp;vec2 centre=mix(a,b,kind==3.?0.:.5)*px;if(kind==3.)centre=a*px;
 q=corner*box;box=vec2(len*.5,flash);vec2 p=centre+dir*q.x+vec2(-dir.y,dir.x)*q.y;
 light/=kind==3.?1.:sqrt(1.+len/(sp*7.));
 vec2 raw=centre/px;float asp=uSize.x/uSize.y;
 /* Light: the colour and strength of what glows around it in the tunnel. Depth: nothing in front of it, and the same dark as the walls far away */
 vec2 uv=vec2(raw.x/asp+.5,.5-raw.y);vec3 L=textureLod(uScene,uv,3.5).rgb*.75+textureLod(uScene,uv,5.5).rgb*.9;float lum=dot(L,vec3(.3,.5,.2)),top=max(L.r,max(L.g,L.b));
 c=mix(c,L/max(top,.02),clamp(top*2.2,0.,1.)*(kind==2.?.45:.72));light*=.34+4.6*lum+2.2*dot(textureLod(uScene,vec2(.5),8.).rgb,vec3(.33));
 float wallN=textureLod(uDepth,uv,0.).r*26.;light*=smoothstep(-.12,.05,wallN-n);
 float R0=length(a/zoom-end);light*=mix(1.,smoothstep(.03,.24,R0),calm());
 float gz=smoothstep(.2,.85,o),rs=length(a/zoom-end*calm());light*=smoothstep(.05+.10*gz,.16+.15*gz,rs)*smoothstep(0.,.10,z)*(1.-smoothstep(.985,1.,z));
 float e=length(raw/vec2(asp*.5,.5)),vg=smoothstep(.55,1.4,e);light*=1.-.94*vg*(.45+.55*vg);
 vec2 tx=vec2(raw.x/.46,(raw.y-.33)/.15);light*=1.-.55*exp(-dot(tx,tx)*dot(tx,tx))*(1.-smoothstep(0.,.34,o));
 float iris=clamp((o-.66)/.28,0.,1.);iris=iris*iris*iris*(iris*(iris*6.-15.)+10.);float ap=mix(-.161,length(vec2(asp,1.))*.5+.165,iris);light*=smoothstep(ap-.16,ap+.16,length(raw));
 col=vec4(c,light);if(n<.06||light<.004)p=vec2(9e5);gl_Position=vec4(p/uSize*2.*vec2(1.,-1.),0.,1.);}
"""

    /** A particle's light: a disc, a streak at speed, a glint or a sliver; the larger, the softer. */
    private const val DUST_LIGHT = """
in vec2 q;in vec4 col;flat in float kind;flat in vec2 box;flat in float core,soft;out vec4 outColor;
void main(){float dx=max(abs(q.x)-box.x,0.),d=length(vec2(dx,q.y)),a;
 if(kind==4.){a=smoothstep(core+.5,core-.5,max(dx,abs(q.y)));}
 else if(kind==3.){a=smoothstep(core*.55+.6,core*.55-.4,abs(q.y)*(1.)+0.*dx)*smoothstep(1.2,0.,dx);}
 else a=mix(smoothstep(core+.55,core-.55,d)+.22*exp(-d*d/(core*core*2.2)),exp(-d*d/(core*core*.95)),soft);
 /* A streak is brightest at its head */
 if(kind<1.5&&box.x>1.)a*=mix(.25,1.25,clamp(q.x/box.x*.5+.5,0.,1.));
 if(kind==2.){float l=core*9.*box.y+.001;a+=box.y*(exp(-abs(q.y)*1.9)*smoothstep(l,0.,abs(q.x))+exp(-abs(q.x)*1.9)*smoothstep(l,0.,abs(q.y)));}
 vec3 c=1.-exp(-1.35*col.rgb*col.a*a);outColor=vec4(c*mix(1.,.36,soft),0.);}
"""
}
