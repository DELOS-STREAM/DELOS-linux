package com.limelight.shell.ui

/**
 * What differs between the tunnels beside their scenes. [pace]: the travel's share, so that a point of the wall passes at the same speed in
 * all of them; [gain]: the scene's light before the one curve. The particles: in how many [streams] (0: everywhere), of which [spread] and
 * [helix] per depth, how far from the middle they fly ([from] to [to] of the wall), and the mapping of the vertex shader's place() they go
 * through ([mode], [bend]).
 */
internal class TunnelRecipe(val pace: Float, val gain: Float, val streams: Float, val spread: Float, val helix: Float, val from: Float, val to: Float, val mode: Float, val bend: Float = 0f)

/**
 * The random numbers of the tunnels' shaders, in whole numbers of 32 bits, which every OpenGL ES 3.0 device works out alike. The usual
 * `fract(sin(n * 127.1) * 43758.5)` is only as good as a GPU's sine: a TV's Mali-G52 gave thousands of particles the same numbers, so all of
 * them flew on one line (2026-12-29). [of] is the same in Kotlin, for tests.
 */
internal object TunnelHash {
    private const val A = 0x7feb352d
    private const val B = 0x846ca68bL.toInt()

    /** 24 bits: as many as a float holds exactly. */
    private const val RANGE = 16_777_216f

    val GLSL = "uint mixed(uint x){x^=x>>16u;x*=${A.toUInt()}u;x^=x>>15u;x*=${B.toUInt()}u;return x^(x>>16u);}\nfloat random(uint n){return float(mixed(n)>>8u)/$RANGE;}\n"

    /** 0 up to, never 1, for the whole number [n]. */
    fun of(n: Int): Float {
        var x = n xor (n ushr 16)
        x *= A
        x = x xor (x ushr 15)
        x *= B
        x = x xor (x ushr 16)
        return (x ushr 8) / RANGE
    }

    /** Number [which] (0 to 5) of the particle [instance]: `H()` of the dust. */
    fun particle(instance: Int, which: Int): Float = of(instance * PER_PARTICLE + which + 1)

    const val PER_PARTICLE = 6
}

/**
 * The GLSL (ES 3.00) of the launch tunnels, one scene each inside the same timeline, and of the particles that fly in them: the maths of the
 * prototype the owner approved (`build/tunely-1`, 2026-12-29), unchanged. A scene writes its picture and, where something solid stands
 * in the way of the particles, its depth. TunnelRenderer draws them; [single] is the classic one for a window without OpenGL.
 *
 * Two things must move together: a scene's speed and bends, and `place()` in [DUST_VERTEX], which puts a particle through the same mapping.
 */
internal object TunnelScenes {
    /** How many particles a tunnel has where the device keeps up ([TunnelBudget]), and the shares of motes, glints and slivers; the rest are fine points. */
    const val DUST = 11000
    const val MOTES = .1f
    const val GLINTS = .025f
    const val SLIVERS = .02f

    fun recipe(tunnel: LaunchTunnel) = when (tunnel) {
        LaunchTunnel.CLASSIC -> TunnelRecipe(.61f, .72f, 0f, .55f, 0f, .4f, .99f, 5f)
        LaunchTunnel.GATES -> TunnelRecipe(1.53f, 1.06f, 3f, .9f, .1f, .45f, 1.35f, 1f)
        LaunchTunnel.HONEYCOMB -> TunnelRecipe(1.05f, 1.14f, 0f, 1f, 0f, .45f, 1f, 0f, bend = .15f)
        LaunchTunnel.COASTER -> TunnelRecipe(.7f, 1.22f, 0f, .6f, 0f, .2f, .85f, 4f)
        LaunchTunnel.EQUALIZER -> TunnelRecipe(1.22f, .62f, 0f, 1f, 0f, .3f, 1.15f, 3f)
        LaunchTunnel.SPIRAL -> TunnelRecipe(.92f, .8f, 0f, 1f, 0f, .55f, 1f, 7f, bend = .17f)
    }

    private const val HEAD = "#version 300 es\nprecision highp float;\nprecision highp int;\n"

    /** A triangle over the whole target. */
    const val FULL_VERTEX = "#version 300 es\nvoid main() { gl_Position = vec4(vec2(gl_VertexID & 1, gl_VertexID >> 1) * 4. - 1., 0., 1.); }"

    /** The tunnel's picture over the full resolution. */
    const val COPY_FRAGMENT = "#version 300 es\nprecision highp float;\nuniform sampler2D uPicture;\nuniform vec2 uSize;\nout vec4 outColor;\n" +
        "void main() { outColor = texture(uPicture, gl_FragCoord.xy / uSize); }"

    val DUST_VERTEX: String get() = HEAD + TunnelHash.GLSL + DUST_UNIFORMS + ARRIVAL + DUST_PLACE
    val DUST_FRAGMENT: String get() = HEAD + BEHIND_TEXT + DUST_LIGHT

    /** The fragment shader of [tunnel]. */
    fun fragment(tunnel: LaunchTunnel): String = HEAD + TunnelHash.GLSL + HASH + shared() + when (tunnel) {
        LaunchTunnel.CLASSIC -> CLASSIC
        LaunchTunnel.GATES -> KIT + GATES + FRAME
        LaunchTunnel.HONEYCOMB -> KIT + HONEYCOMB + FRAME
        LaunchTunnel.COASTER -> KIT + COASTER + FRAME
        LaunchTunnel.EQUALIZER -> KIT + EQUALIZER + FRAME
        LaunchTunnel.SPIRAL -> KIT + SPIRAL + FRAME
    }

    private fun shared() = UNIFORMS + BEHIND_TEXT + STEP_BACK + ARRIVAL + LIGHT

    /** [LaunchTunnel.CLASSIC] as one shader of the window's own renderer (AGSL, SkSL): the same source without its preprocessor and its GL ends. */
    fun single(): String {
        val lines = (HASH_WITHOUT_INTEGERS + shared() + CLASSIC.substringBefore("void main()")).lines()
        val names = lines.filter { it.startsWith("#define ") }.map { it.removePrefix("#define ").split(' ', limit = 2) }
        val source = lines.filterNot { it.startsWith("#define ") || it.startsWith("layout(") }.joinToString("\n")
        // The last first: one may be made of another
        return names.asReversed().fold(source) { text, (name, value) -> text.replace(Regex("\\b$name\\b")) { value } } + "\nvec4 main(vec2 at) { return today(at); }"
    }

    /** A random number for the whole number [n], from 0 on. */
    private const val HASH = "float hash(float n){return random(uint(n));}\n"

    /** The same for [single]: its language has no whole numbers to mix. */
    private const val HASH_WITHOUT_INTEGERS = "float hash(float n) { return fract(sin(n * 127.1 + 311.7) * 43758.5453); }\n"

    /** What every scene is told: the timeline and the colours of the side ([TunnelColours]). */
    private const val UNIFORMS = """
uniform vec2 uResolution; uniform float uTime,uProgress,uOpening,uTravel,uPace,uGain;
uniform vec3 P0,P1,P2,P3,PW,PG;
layout(location=0) out vec4 outColor;layout(location=1) out vec4 outDepth;
"""

    /** How far the tunnel steps back behind the information at `raw`, in heights of the screen from its middle ([TunnelText.behind]). */
    private val BEHIND_TEXT = "uniform vec4 uText;uniform float uCeiling;" + TunnelText.shade("vec2", "vec4")

    /** The tunnel makes room, never the text: darkened as a whole, its white down to the ceiling. After the tone curve. The classic tunnel's constants. */
    private const val STEP_BACK = """
vec3 stepBack(vec3 c,vec2 raw,float o){return c*pow(uCeiling,textShade(raw,uText,o)/2.2);}
const vec2 uCenter = vec2(.5, .5);
const float uDepth = .28;
const float uThroat = .045;
const float uWallGain = .62;
const float uSpokes = 44.;
const float uBandFrequency = 5.2;
const float uSwirl = .22;
const float uStreakLength = .78;
const float uAberration = .0016;

float segment(vec2 p, vec2 a, vec2 b) {
    vec2 ab = b - a;
    return length(p - a - ab * clamp(dot(p - a, ab) / max(dot(ab, ab), .000001), 0., 1.));
}
"""

    /** The way into the stream, one for every scene and its particles; its numbers have their twins in [HyperspaceTimeline]. */
    private const val ARRIVAL = """
#define BASE (${HyperspaceConfig.VELOCITY}+uProgress*uProgress*${HyperspaceConfig.ACCELERATION})
/* The arrival, the same for all six and for their particles. o: uOpening, linear over OPENING_MS. The speed only ever grows: the flight's
   own, plus a square; the zoom's rate grows as well. Nothing starts anew and nothing stands. */
float zoomOf(float o){return exp(${HyperspaceConfig.EXIT_ZOOM}*o*o);}
float speedOf(float o){return BASE+${HyperspaceConfig.EXIT_SURGE}*o*o;}
float calm(){float x=clamp(uOpening/.5,0.,1.);return 1.-x*x*x*(x*(x*6.-15.)+10.);}
/* The far end is black. It comes nearer all the time and the picture opens out of it while the walls still rush by at the edges */
vec2 dark(float o){float g=smoothstep(.10,.75,o);return vec2(.030+.15*g,.125+.15*g);}
float blackEnd(vec2 s,vec2 c,float o){vec2 d=dark(o);return smoothstep(d.x,d.y,length(s-c));}
float picture(float r,float aspect,float o){if(o>=1.)return 0.;float ap=mix(-.161,length(vec2(aspect,1.))*.5+.165,pow(clamp((o-${HyperspaceConfig.OPENS_AT})/(1.-${HyperspaceConfig.OPENS_AT}),0.,1.),${HyperspaceConfig.OPENS_POWER}));return smoothstep(ap-${HyperspaceConfig.OPENING_EDGE},ap+${HyperspaceConfig.OPENING_EDGE},r);}
float vignette(vec2 raw,float aspect){float e=length(raw/vec2(aspect*.5,.5));float q=smoothstep(.55,1.40,e);return 1.-.94*q*(.45+.55*q);}
"""

    /** One light for all: how a rare glint covers what it crosses, the tone, and the end of every scene. */
    private const val LIGHT = """
float flown(float o){return (uTravel+${HyperspaceConfig.OPENING_MS / 1000f}*(BASE*o+${HyperspaceConfig.EXIT_SURGE}*o*o*o/3.))*uPace;}
/* The glint: a role of its own for a rare flash or one thin line (PlayStation's gold; elsewhere the accent). It covers what lies under it, so gold over blue never turns green */
vec3 lay(vec3 c,vec3 k,float a){return c*(1.-.9*min(a,1.))+k*a;}
/* Light: one curve for all six (owner: the gentle strength). x: exposure, y: the knee where highlights begin to give way, z: the brightest they get, w: how much of its own hue a bright light keeps */
const vec4 TONE=vec4(1.42,.62,.93,.45);
vec3 tone(vec3 c){c=max(c,vec3(0.))*uGain*TONE.x;float m=max(c.r,max(c.g,c.b))+1e-5;c=mix(1.-exp(-c),c/m*(1.-exp(-m)),TONE.w);c=pow(c,vec3(1.12));
 m=max(c.r,max(c.g,c.b))+1e-5;float k=TONE.y,r=TONE.z-k;return m>k?c*(k+r*(1.-exp(-(m-k)/r)))/m:c;}
/* The end of every scene: the dark far end, the light at the screen's edge, the vignette, the tone, the place behind the information, the grain */
vec3 finish(vec3 c,vec2 raw,vec2 s,vec2 end,float aspect,float o,vec2 fc){
 /* The colour of the ground glows softly around the far end */
 c+=P0*.22*exp(-length(s-end)*3.2);c*=blackEnd(s,end,o);float edge=smoothstep(.28,.93,length(raw)),ea=atan(raw.y,raw.x);
 c+=(P1*pow(.5+.5*sin(ea*2.-uTime*.72),6.)+P3*.5*pow(.5+.5*cos(ea*3.+uTime*.43+1.2),8.))*edge*.13*(1.-smoothstep(.1,.6,o));
 c=stepBack(tone(c*vignette(raw,aspect)),raw,o);return max(c+(hash(dot(fc,vec2(7.,113.)))-.5)/255.,vec3(0.));}
"""

    /** Noise, the palette in turn, and the bends the scenes share. */
    private const val KIT = """
#define TAU 6.2831853
float h21(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float h31(vec3 p){p=fract(p*.1031);p+=dot(p,p.zyx+31.32);return fract((p.x+p.y)*p.z);}
vec2 gC=vec2(0.);float gD=99.;
mat2 rot(float a){float c=cos(a),s=sin(a);return mat2(c,-s,s,c);}
float vn(vec3 p){vec3 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
 return mix(mix(mix(h31(i),h31(i+vec3(1,0,0)),f.x),mix(h31(i+vec3(0,1,0)),h31(i+vec3(1,1,0)),f.x),f.y),
            mix(mix(h31(i+vec3(0,0,1)),h31(i+vec3(1,0,1)),f.x),mix(h31(i+vec3(0,1,1)),h31(i+vec3(1,1,1)),f.x),f.y),f.z);}
float vn2(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
 return mix(mix(h21(i),h21(i+vec2(1,0)),f.x),mix(h21(i+vec2(0,1)),h21(i+vec2(1,1)),f.x),f.y);}
/* One order of colours for all six: the main one in every other place, then the accent, the third and once in eight the main one lit up */
vec3 pal(float k){k=mod(floor(k),8.);return mod(k,2.)<1.?P1:k<2.?P2:k<4.?P3:k<6.?P2:mix(P1,PW,.45);}
vec3 sol(float k){return pal(k);}
vec2 path(float z){return calm()*vec2(sin(z*.23)+.5*sin(z*.11+1.3),cos(z*.19)+.4*sin(z*.13))*.9;}
/* A tube that winds: the wall's depth is .5/r, its middle moves off the screen's */
vec2 windOf(float T,float k){return calm()*vec2(sin(T*.31)+.5*sin(T*.17+2.),cos(T*.24)+.4*sin(T*.13))*k;}

vec2 gpath(float z){return path(z*.82);}
float lean(vec2 s){return .72*exp(-dot(s,s)/.3528);}
vec2 windSoft(vec2 s,float T,float k){vec2 w=windOf(T,k);gC=vec2(0.);for(int i=0;i<8;i++)gC=mix(gC,-w*lean(gC),.7);return s+w*lean(s);}
"""

    /** The timeline around `scene()`. */
    private const val FRAME = """
void main(){
 vec2 fc=gl_FragCoord.xy;fc.y=uResolution.y-fc.y;float aspect=uResolution.x/uResolution.y,o=clamp(uOpening,0.,1.);
 vec2 raw=(fc/uResolution-.5)*vec2(aspect,1.),s=raw/zoomOf(o);float opacity=picture(length(raw),aspect,o);
 if(opacity<=0.){outColor=vec4(0.);outDepth=vec4(1.);return;}
 vec3 c=scene(s,flown(o),uTime,o);outColor=vec4(finish(c,raw,s,gC,aspect,o,fc),1.)*opacity;outDepth=vec4(min(gD/26.,1.));}
"""

    /** DELOS's first tunnel, with finer grooves. */
    private const val CLASSIC = """
#define uBg (P0*.45)
#define uGold (P2*1.5)
#define uCyan (P1*1.3)
#define uIndigo (P3*1.0)
vec4 today(vec2 fragCoord) {
    vec2 uv = fragCoord / uResolution;
    float aspect = uResolution.x / uResolution.y;
    vec2 screen = (uv - uCenter) * vec2(aspect, 1.);
    float o = clamp(uOpening, 0., 1.);
    // Revealed pixels skip all 48 streak/cloud iterations. There is no stream child shader.
    if (o >= 1.) return vec4(0.);
    float opacity = picture(length(screen), aspect, o);
    if (opacity <= 0.) return vec4(0.);
    screen /= zoomOf(o);
    float t = uTime, travel = flown(o);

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
    vec3 tint = mix(uIndigo, uCyan, .5 + .5 * cos(theta * 2.));
    vec3 color = uBg * .16 + tint * wall * glow * uWallGain * 2.6;
    color += uCyan * wall * ribs * (.30 + .50 * uProgress); float fine = pow(.5 + .5 * cos(theta * uSpokes * 3. + turn * 2.), 24.), rings = pow(.5 + .5 * cos(depth * 34. + travel * 22.), 18.) * smoothstep(.10, .5, r); color += mix(uIndigo, uCyan, .6) * wall * (fine * .11 + rings * .13 + fine * rings * .8); float run = pow(.5 + .5 * sin(depth * 1.1 + travel * 2.2 + floor(theta * uSpokes / 6.2831853 + .5) * 2.4), 14.); float rib = floor(theta * uSpokes / 6.2831853 + .5); bool rare = mod(rib, 3.) < 2.; if (!rare) color += mix(uCyan, uGold, .35) * wall * ribs * run * 1.5; else color = lay(color, PG * 2., wall * ribs * run * 1.3);
    /* The travelling band covers what it crosses (gold over cyan would glow green) and gives way as it comes near and wide */
    color = lay(color, uGold, wall * pow(max(.5 + .5 * cos(depth * uBandFrequency + travel * 3.4 + .24), 0.), 28.) * .42 * (1. - .82 * smoothstep(.22, .62, r)));
    color += uIndigo * exp(-r * 4.) * .08;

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
        vec3 streak = mod(fi, 6.) < 1. ? uGold : (mod(fi, 6.) > 4. ? uIndigo : uCyan);
        float gain = 1.7 * smoothstep(.04, .16, radius) * (1. - smoothstep(1.8, 4., radius)) * (.45 + .8 * uProgress);
        color += (streak * (core + bloom) + vec3(.08, .015, .16) * split) * gain;
    }

    /* Half of the old clouds: they only dim a little, and they pay for the sparks */
    for (int j = 0; j < 12; j++) {
        // Independent seeds, one jittered angular stratum per puff; deliberately not mirrored.
        float f = float(j) * 2., seed = hash(f + 231.), layer = mod(f, 3.);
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
        vec3 shadow = mix(uBg * .075, uIndigo * .012, seed);
        float veil = clamp(density * .20 * (1.35 + pulse * .11), 0., .91);
        color = mix(color, shadow, veil);
        float rim = exp(-pow((body - .32) * 7., 2.)) * billow * envelope;
        color += mix(uIndigo, uCyan, seed) * rim * .028 * (.5 + .5 * pulse);
    }

    return vec4(finish(color, (uv - uCenter) * vec2(aspect, 1.), screen, vec2(0.), aspect, o, fragCoord), 1.) * opacity;
}
void main() { outColor = today(vec2(gl_FragCoord.x, uResolution.y - gl_FragCoord.y)); outDepth = vec4(1.); }
"""

    /** Divided rings of light in bends. */
    private const val GATES = """
float gate(vec2 p,float id){float g=TAU/3.,a=abs(mod(atan(p.y,p.x)+id*.5,g)-g*.5),h=.80;return a<h?abs(length(p)-1.05):length(length(p)*vec2(cos(a),sin(a))-1.05*vec2(cos(h),sin(h)));}
vec3 scene(vec2 s,float travel,float t,float o){
 float T=travel*1.5,f=fract(T),b=floor(T);vec2 cam=gpath(T),look=(gpath(T+5.)-cam)/5.;
 vec3 c=P0*(.05+.45*exp(-length(s)*3.));gC=(gpath(T+9.)-cam-look*9.)*.42/9.;float vis=1.;
 for(int i=0;i<20;i++){float n=float(i)+1.-f+.02,id=b+float(i);
  vec2 ce=(gpath(T+n)-cam-look*n)*.42/n;float sc=.95/n;vec2 p=rot(.42*sin(id*.19)-.34*sin(T*.19))*(s-ce)/sc;
  float here=vis;vec3 was=c;vis*=smoothstep(1.48,1.30,length(p));if(here<.01)break;float d=gate(p,id)*sc,w=.0011+.0105*sc;
  float light=.45+1.2*pow(.5+.5*sin(id*.8-t*2.6),4.);
  float fade=smoothstep(20.,8.,n)*smoothstep(.25,.75,n);
  float d2=abs(d-.055*sc);
  /* Detail: a scale of fine ticks inside, a thin dashed ring outside that turns the other way, lights at the ends */
  float pr=length(p),pa=atan(p.y,p.x),px=.0011/sc,dt=smoothstep(.35,.9,sc);
  float tk=abs(fract((pa+id*.5+t*.10)*96./TAU)-.5),big=step(.5,abs(fract((pa+id*.5+t*.10)*12./TAU)-.5)*2.-.40);
  c+=pal(id+1.)*smoothstep(.17+px*8.,.17,.5-tk)*smoothstep(.93+.03*big+px,.93+.03*big,pr)*smoothstep(.89-px,.89,pr)*(.30+.5*big)*fade*dt*smoothstep(.05,.75,n);
  float da=smoothstep(.30,.24,abs(fract((pa-id*.8-t*.16)*18./TAU)-.5)),l3=abs(pr-1.21);
  float thin=exp(-l3*l3/(.00003+px*px*1.6))*da*.50*fade;if(mod(id,2.)<1.)c=lay(c,PG*3.4,min(thin*1.6,1.));else c+=pal(id+2.)*thin;
  if(d<w*1.2&&here>.5)gD=min(gD,n);
  c+=pal(id)*(exp(-d*d/(w*w))*1.5+exp(-d2*d2/(w*w*.12))*.45+exp(-d/(.012+.09*sc))*.26)*light*fade;c=mix(was,c,here);}return c;}
"""

    /** Walls of hexagonal tiles that light up in waves. */
    private const val HONEYCOMB = """
vec3 scene(vec2 s,float T,float t,float o){
 s=windSoft(s,T,.15);
 float r=length(s),N=16.,z=.5/(r+.012),u=atan(s.y,s.x)/TAU*N+T*.12,v=(z+T*1.15)*N/3.14159;
 vec2 p=vec2(u,v*.55),rep=vec2(1.,1.7320508),h=rep*.5;vec2 a=mod(p,rep)-h,b=mod(p-h,rep)-h;vec2 g=dot(a,a)<dot(b,b)?a:b,id=p-g;
 id.x=mod(floor(id.x*2.+.5),N*2.);id.y=floor(id.y/.8660254+.5);
 vec2 q=abs(g);float e=.5-max(dot(q,vec2(.5,.8660254)),q.x);
 float aa=clamp(.012+.0045/(r*r+.004),.0,.5),rn=h21(id*.137+3.),rn2=h21(id*.071+9.);
 float wave=pow(.5+.5*sin(id.y*.13-t*1.1+rn*3.2),5.),blink=pow(.5+.5*sin(t*(.5+rn2*1.4)+rn*40.),10.);
 vec3 K=sol(rn2*8.);float on=step(.34,rn)*(wave*.80+blink*.50);float dt=smoothstep(.34,.02,aa);
 float bevel=smoothstep(0.,.22,e),face=smoothstep(.02,.05+aa,e);
 float lightside=.5+.5*dot(normalize(g+.0001),normalize(vec2(-.4,.9)));
 vec3 c=P0*(.08+.17*rn*bevel)+mix(P0,P1,.35)*(1.-bevel)*lightside*.28;
 c+=K*on*face*(.18+.62*smoothstep(.5,.0,e)*.7+.25*bevel);
 c+=mix(P1,P2,wave)*exp(-pow(e/(.016+aa*.35),2.))*(.26+.85*wave);
 float in1=exp(-pow((e-.115)/(.007+aa*.3),2.)),in2=exp(-pow((e-.17)/(.005+aa*.3),2.))*step(.5,h21(vec2(floor(atan(g.y,g.x)*3.8197+.5),rn*50.)));
 c+=mix(K,PW,.35)*(in1*(.14+.55*on)+in2*(.10+.45*on))*dt;
 float stud=length(vec2(e-.065,fract(atan(g.y,g.x)*.9549297+.5)-.5)*vec2(1.,.45));float lamp=smoothstep(.022+aa*.5,.012,stud)*(.35+on)*dt;if(rn>.72)c=lay(c,PG*1.8,lamp);else c+=mix(P1,PW,.35)*lamp;if(rn2>.66)c=lay(c,PG*2.6,in1*(.25+wave)*dt);
 float brushed=vn2(vec2(g.x*70.+rn*99.,g.y*5.));c*=1.+(brushed-.5)*.35*face*dt;
 float gl=pow(max(0.,1.-abs(dot(g,vec2(.6,.8))-.32*sin(t*.5+rn*20.+T*.3))*7.),3.);c+=mix(P1,PW,.4)*gl*face*.16*dt;
 float fog=smoothstep(.05,.42,r);c*=mix(1.,fog,.3+.7*calm());
 return c;}
"""

    /** A ride through rings of small lights, thrown from side to side. */
    private const val COASTER = """
vec2 track(float z){return calm()*vec2(sin(z*.115)*1.9+sin(z*.047)*2.4,cos(z*.09)*1.25+sin(z*.061)*1.4);}
vec3 scene(vec2 s,float travel,float t,float o){
 float T=travel*4.2,f=fract(T),b=floor(T);vec2 cam=track(T),look=(track(T+7.)-cam)/7.;
 s=rot((track(T+9.).x-cam.x)*.055)*s;
 vec3 c=P0*(.05+.35*exp(-length(s)*2.5));gC=(track(T+15.)-cam-look*15.)/15.;float vis=1.;
 for(int i=0;i<34;i++){float n=float(i)+1.-f+.05,id=b+float(i);vec2 ce=track(T+n)-cam-look*n;
  float Z=n*.62;vec2 p=s*Z-ce*.62;float rr=length(p),here=vis;vis*=smoothstep(1.52,1.34,rr);if(here<.01)break;vec3 was=c;if(abs(rr-1.05)>.35+.02*Z)continue;
  float dn=mod(atan(p.y,p.x)-1.5708+TAU*.5,TAU)-TAU*.5;float M=30.,an=atan(p.y,p.x)/TAU*M+mod(id,2.)*.5,k=floor(an+.5),da=(an-k)/M*TAU*rr;
  float d=length(vec2(rr-1.05,da));float hue=h21(vec2(mod(k,M),floor(id/6.)));
  float run=pow(.5+.5*sin(id*.32-t*3.2+hue*1.2),5.);float w=.017+.0014*Z;
  float fade=smoothstep(22.,8.,n)*smoothstep(.2,.9,n);bool big=mod(id,6.)<1.;
  vec3 K=big?mix(P2,PW,.08):pal(hue*8.);
  c+=K*(exp(-d*d/(w*w))*2.1+exp(-d/(w*3.2))*.5)*(.35+1.15*run)*fade;
  float lr=abs(rr-1.05),wr=.010+.0014*Z;
  c+=mix(P1,PW,.08)*exp(-lr*lr/(wr*wr))*smoothstep(.42,.36,abs(dn))*(.35+.9*run)*fade;
  float q2=length(vec2(rr-1.05,(abs(dn)-.40)*rr));c+=mix(P2,PW,.10)*(exp(-q2*q2/(wr*wr*5.))*1.9+exp(-q2*22.)*.30)*fade;
  float m2=60.,a2=(atan(p.y,p.x)/TAU*m2),d5=length(vec2(rr-1.17,(fract(a2)-.5)/m2*TAU*rr));float dot_=exp(-d5*d5/(wr*wr*.45))*.55*fade*smoothstep(20.,6.,n);if(mod(id,3.)<2.)c=lay(c,PG*4.,min(dot_*1.4,1.));else c+=pal(id*.5+1.)*dot_;
  if(big){float l=abs(rr-1.05);c+=K*(exp(-l*l/(w*w*.2))*.75+exp(-l/.05)*.18)*fade;}
  c=mix(was,c,here);}
 return c;}
"""

    /** Rings of bars that move like an equalizer's. */
    private const val EQUALIZER = """
/* The bend gives way with the depth, so far rings stay inside one another and the dark end stays round. The same in place() and farEnd() of the dust */
float ease7(float n){return 1./(1.+.03*n*n);}
vec3 scene(vec2 s,float travel,float t,float o){
 float T=travel*2.0,f=fract(T),b=floor(T);vec2 cam=path(T*.7),look=(path(T*.7+4.)-cam)/4.;
 vec3 c=P0*(.05+.4*exp(-length(s)*3.));gC=(path(T*.7+7.)-cam-look*7.)*.42/10.*ease7(10.);float vis=1.;
 for(int i=0;i<22;i++){float n=float(i)+1.-f+.02,id=b+float(i);vec2 ce=(path(T*.7+n*.7)-cam-look*n*.7)*.42/n*ease7(n);
  float Z=n*.95;vec2 p=(s-ce)*Z;float r=length(p),here=vis;vis*=smoothstep(1.52,1.34,r);if(here<.01)break;if(r>1.75||r<.45)continue;vec3 was=c;
  float M=64.,an=atan(p.y,p.x)/TAU*M+id*.0,k=mod(floor(an),M),g=fract(an)-.5,x=k/M*TAU;
  float beat=pow(.5+.5*sin(id*.55-t*3.),3.);
  float len=.05+.42*pow(.5+.5*sin(x*3.+id*.45+t*1.7),2.)*(.35+.65*vn(vec3(cos(x)*3.,sin(x)*3.,id*.35+t*1.4)))+.14*beat;
  /* Far bars are short: what stands around the dark end is the rings' round edge, not the tips of the bars */
  len*=mix(.16,1.,smoothstep(8.5,3.,n));
  float R=1.16,wx=abs(g)/M*TAU*r,dy=max(max(R-len-r,r-R),0.),dx=max(wx-.026,0.),d=length(vec2(dx,dy));
  float px=.0011*Z;if(d<.004&&here>.5)gD=min(gD,n);float bar=smoothstep(px*2.+.003,0.,d),lev=clamp((R-r)/.5,0.,1.);
  vec3 K=mix(mix(P1,P3,smoothstep(.20,.52,lev)*.9),P2,smoothstep(.50,.88,lev));
  float seg=.55+.45*smoothstep(.15,.32,abs(fract((R-r)*26.)-.5)*2.);
  float fade=smoothstep(14.,5.,n)*smoothstep(.25,.8,n);
  c+=(K*bar*seg*(.45+.95*beat)+K*exp(-d*24.)*.20+mix(K,PW,.40)*bar*smoothstep(.035,.0,abs(r-(R-len)))*.6)*fade;
  float pk=R-len-.035-.05*pow(.5+.5*sin(x*5.+id*.9+t*.9),2.);float cap=smoothstep(px*2.+.004,0.,max(abs(r-pk)-.006,wx-.026))*fade;if(mod(id,2.)<1.)c=lay(c,PG*2.2,cap);else c+=mix(P2,PW,.2)*cap*.9;
  float sc2=abs(fract(an*.5)-.5)/M*2.*TAU*r;c+=mix(P1,PW,.3)*smoothstep(px*2.+.003,0.,max(abs(r-R-.075)-.014,sc2-.004))*.55*fade;
  float l=abs(r-R-.035);c+=mix(P1,PW,.3)*exp(-l*l/(.00012+px*px*4.))*.45*fade;c=mix(was,c,here);}
 return c;}
"""

    /** Three broad ribbons of light that wind round the tunnel. */
    private const val SPIRAL = """
vec3 scene(vec2 s,float T,float t,float o){
 s=windSoft(s,T,.17);float r=length(s),u=atan(s.y,s.x)/TAU,z=.5/(r+.012),v=z+T*1.15,dz=.0024/(r*r+.0025);
 vec3 c=P0*(.10+.12*pow(.5+.5*cos(u*TAU*30.),6.));
 /* Three thick turns */
 float a=v*.55-u*3.+t*.10,k=floor(a),g=fract(a)-.5,aa=dz*.55;float turn=mod(k,3.);vec3 K=turn<1.?P1*1.05:turn<2.?P2*.66:P3*.70;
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
 float a2=v*.80+u*5.-t*.22,g2=abs(fract(a2)-.5),w2=.018+aa*.9;float wire=exp(-pow(g2/w2,2.))*(1.-band*.8)*.55*(.4+.8*pow(.5+.5*sin(v*1.7+t*1.5),4.));if(mod(floor(a2),5.)<2.)c=lay(c,PG*2.8,wire);else c+=mix(P2,PW,.1)*wire;
 float fog=smoothstep(.04,.32,r);c*=mix(1.,fog,.3+.7*calm());
 return c;}
"""

    /** What the particles are told. */
    private const val DUST_UNIFORMS = """
uniform vec2 uSize;uniform float uTime,uTravel,uProgress,uOpening,uPx;uniform vec4 uStream,uKinds;uniform vec3 uR;uniform sampler2D uScene,uDepth;uniform float uMode,uK;uniform vec3 P1,P2,P3,PW,PG;uniform float uPace,uGlint;
out vec2 q;out vec4 col;flat out vec3 heart;flat out float kind;flat out vec2 box;flat out float core,soft,gold;
#define TAU 6.2831853
/* The particle's own number k, 0 to 5 */
float H(uint k){return random(uint(gl_InstanceID)*${TunnelHash.PER_PARTICLE}u+k+1u);}
"""

    /** Where a particle is, how it moves by itself, and what light it takes from the tunnel around it. */
    private const val DUST_PLACE = """
vec2 path(float z){return calm()*vec2(sin(z*.23)+.5*sin(z*.11+1.3),cos(z*.19)+.4*sin(z*.13))*.9;}
vec2 gpath(float z){return path(z*.82);}
vec2 track(float z){return calm()*vec2(sin(z*.115)*1.9+sin(z*.047)*2.4,cos(z*.09)*1.25+sin(z*.061)*1.4);}
/* The equalizer's bend gives way with the depth */
float ease7(float n){return 1./(1.+.03*n*n);}
/* How lively the sparks are and how bright all of the dust is (owner: the strong and the gentle strength) */
const float LIVE=1.6,DUST=.92;
float th0,rad,lane;
vec2 dir2(float a){return vec2(cos(a),sin(a));}
/* A spark's own motion, in the tunnel's own space: across it (off the wall, round it), its rise in warm air, along it. sparkOf() fills them for a moment */
vec2 own=vec2(0.);float rise=0.;
/* Its place in the tunnel's cross-section, the wall at 1: direction and distance. Never through the wall it belongs to, never into the middle */
vec3 across(float a){vec2 d=dir2(a),c=d*max(rad+own.x,.12)+vec2(-d.y,d.x)*own.y+vec2(0.,-rise);float l=max(length(c),1e-4);return vec3(c/l,clamp(l,.12,uR.y));}
/* An air that neighbours share: a slow swirl round the wall (a) and along it (v), free of divergence as the curl of a stream function is. x round, y along */
vec2 air(float a,float v,float t){float p=2.*a+1.7*v+.83*t,q=3.*a-2.3*v-1.31*t+1.9,s=5.*a+3.1*v+2.07*t+4.2;
 return vec2(1.7*cos(p)-1.38*cos(q)+.93*cos(s),-(2.*cos(p)+1.8*cos(q)+1.5*cos(s))*.55)*.36;}
/* Everything at one moment t, so that both ends of the shutter have their own. h: the particle's own numbers, life 0..1 from the far end to the eye. Returns the way along the tunnel */
float sparkOf(vec4 h,float a,float v,float life,float live,float t){float r=.75+.9*h.x;vec4 f=TAU*h.wzyx;
 vec2 w=air(a,v,t);
 float x=.55*sin(t*1.93*r+f.x)+.30*sin(t*3.37*r+f.y)+.15*sin(t*5.71*r+f.z),y=.55*sin(t*1.61*r+f.y)+.30*sin(t*2.89*r+f.w)+.15*sin(t*5.13*r+f.x),k=.6*sin(t*1.27*r+f.z)+.4*sin(t*2.71*r+f.x);
 /* Now and then a quick swerve aside and back */
 float sw=smoothstep(.72,1.,sin(t*(.61+.37*h.y)+f.w))*sin(t*2.3*r+f.z);
 own=live*vec2(-.055*(1.+x)-.045*(1.+w.y*.7),.070*y+.105*w.x+.13*sw);rise=live*(.075*life+.020*(1.+w.y));
 return live*(.10*k+.16*w.y);}
/* The inverse of windSoft() in the scenes: where on the screen a point of the straight tube is seen */
float lean(vec2 s){return .72*exp(-dot(s,s)/.3528);}
vec2 bend(vec2 p,vec2 w){vec2 s=p;for(int i=0;i<8;i++)s=mix(s,p-w*lean(s),.7);return s;}
vec2 windOf(float tr,float k){return calm()*vec2(sin(tr*.31)+.5*sin(tr*.17+2.),cos(tr*.24)+.4*sin(tr*.13))*k;}
/* A tube that winds: the particle stands at rad between the tube's middle and its wall, both at the same depth */
vec2 tube(float a,float r,float tr,float k){vec3 c=across(a);vec2 w=windOf(tr,k),p=c.xy*max(r,0.),s=bend(p,w),m=(s+bend(-p,w))*.5;return mix(m,s,c.z);}
vec2 at(float a){vec3 c=across(a);return c.xy*c.z;}
/* Screen place (height 1) at depth n of a particle standing at v in the tunnel, after the travel tr */
vec2 place(float n,float v,float tr,float tm){float a=th0+uStream.z*v;
 if(uMode<.5)return tube(a-TAU*.12*tr/16.,.5/n-.012,tr,uK);
 if(uMode>6.5)return tube(TAU*(v*.55+tm*.10-th0)/3.,.5/n-.012,tr,uK);
 if(uMode>4.5){vec3 c=across(a);vec2 q=c.xy*max(.28/n-.065,0.)*c.z,s=q;for(int i=0;i<12;i++)s=mix(s,q/(1.+1.15*vec2(s.y*s.y,s.x*s.x)),.6);return s;}
 float T=v-n;
 if(uMode<1.5){vec2 c=gpath(T),l=(gpath(T+5.)-c)/5.;return (gpath(v)-c-l*n)*.42/n+at(a-.34*sin(T*.19))*.95/n;}
 if(uMode<3.5){vec2 c=path(T*.7),l=(path(T*.7+4.)-c)/4.;return (path(v*.7)-c-l*n*.7)*.42/n*ease7(n)+at(a)*1.05/n;}
 vec2 c=track(T),l=(track(T+7.)-c)/7.,s=(track(v)-c-l*n)/n+at(a)*1.6/n;float b=-(track(T+9.).x-c.x)*.055;return mat2(cos(b),-sin(b),sin(b),cos(b))*s;}
/* The black far end of the scene (gC in the scenes) */
vec2 farEnd(float tr,float T){if(uMode<.5||uMode>6.5)return bend(vec2(0.),windOf(tr,uK));if(uMode>4.5)return vec2(0.);
 if(uMode<1.5){vec2 c=gpath(T),l=(gpath(T+5.)-c)/5.;return (gpath(T+9.)-c-l*9.)*.42/9.;}
 if(uMode<3.5){vec2 c=path(T*.7),l=(path(T*.7+4.)-c)/4.;return (path(T*.7+7.)-c-l*7.)*.42/10.*ease7(10.);}
 vec2 c=track(T),l=(track(T+7.)-c)/7.;return (track(T+15.)-c-l*15.)/15.;}
void main(){vec2 corner=vec2(gl_VertexID&1,gl_VertexID>>1)*2.-1.;
 float h1=H(0u),h2=H(1u),h3=H(2u),h4=H(3u),h5=H(4u);lane=h4;
 float rate=uMode<.5||uMode>6.5?1.15:uMode<1.5?1.5:uMode<3.5?2.:uMode<4.5?4.2:3.4/5.2,N=uMode<.5||uMode>5.5?7.:uMode<3.5?13.:uMode<4.5?26.:3.2,lens=uMode<.5||uMode>5.5?1.6:uMode>4.5?2.9:1.;
 float T=uTravel*rate,z=fract(h1+T/N),n=N*(1.-z)+.02;
 float o=clamp(uOpening,0.,1.),speed=speedOf(o)*rate*uPace;
 float g=(h2+h5+H(5u)-1.5)*uStream.y;th0=uStream.x>.5?floor(h3*uStream.x)/uStream.x*TAU+g*1.5:h3*TAU;if(uMode>6.5)th0=floor(h3*3.)+(h4<.78?.5+(h2-.5)*.38:h5);rad=mix(uR.x,uR.y,h3*7.-floor(h3*7.)<.68?1.-.22*h4*h4:sqrt(h4));
 float zoom=zoomOf(o),zoom0=zoomOf(max(0.,o-.016/${HyperspaceConfig.OPENING_MS / 1000f}));
 float k=h5;kind=k<uKinds.x?1.:k<uKinds.x+uKinds.y?2.:k<uKinds.x+uKinds.y+uKinds.z?3.:k<uKinds.x+uKinds.y+uKinds.z+uKinds.w?4.:0.;
 float near=smoothstep(0.,1.,z),size=(kind==0.?mix(.46,.78,h2*h2):kind==1.?mix(.95,1.75,h2*h2):kind==2.?mix(1.,1.6,h2):kind==3.?mix(1.1,1.7,h2):mix(1.2,2.2,h2))*(kind==0.?clamp(1.15/pow(max(n,.05)*lens,.62),.66,1.12):clamp(1.15/pow(max(n,.05)*lens,.62),.30,2.1));
 /* A few are much larger. What is large on the screen is out of focus: soft, and its light spread over its area */
 float big=kind<1.5?1.+7.5*pow(fract(h2*91.7+h4*37.3+h1*13.1),5.):1.;size=min(size*big,17.);soft=kind<1.5?smoothstep(1.1,4.6,size):0.;
 /* The smallest are the liveliest, the large soft ones calm; on the way out all give in to the one pull */
 float live=LIVE*mix(1.15,.22,smoothstep(1.2,4.5,size))*(.65+.7*h4)*(1.-.85*smoothstep(0.,.45,o));vec4 hs=vec4(h2,h3,h5,fract(h1*17.3+h4*5.1));
 /* The shutter: how far it flew while the frame was open, its own motion included. A line at speed, a point at rest */
 float dn=speed*.016,v=n+T,along=N/7.,ang=th0,dv=sparkOf(hs,ang,v/along,z,live,uTime)*along;
 float na=max(n+dv,.03);vec2 a=place(na,v+dv,uTravel,uTime)*zoom;
 dv=sparkOf(hs,ang,v/along,z-dn/N,live,uTime-.016)*along;vec2 b=place(max(n+dv,.03)+dn,v+dv,uTravel-dn/rate,uTime-.016)*zoom0,end=farEnd(uTravel,T);n=na;
 /* The glow of a spark: it breathes unevenly, some nearly die and some flare up; each for itself, so no area flashes */
 float fr=.8+1.1*h3,fl=.5+.27*sin(uTime*2.3*fr+h2*90.)+.15*sin(uTime*4.1*fr+h5*70.)+.08*sin(uTime*7.3*fr+h4*50.),up=max(0.,sin(uTime*.71*fr+h5*60.)*sin(uTime*.43*fr+h2*40.));
 float tw=clamp(1.35*fl*fl*(3.-2.*fl)+1.5*up*up*up*up,0.,2.2),flash=pow(max(0.,sin(uTime*(.5+.9*h2)+h3*80.)),18.);
 gold=fract(h1*31.7+h3*11.3)<uGlint*(kind==0.?1.:.45)?1.:0.;vec3 tint=gold>.5?PG:h2<.55?P1:h2<.80?P2:h2<.96?P3:PW;if(soft>.6)tint=P1;
 /* A spark: a tiny core, nearly white in its own colour, and a small soft halo around it. Small and far it is deep (gold turns to amber), near and bright it is pale */
 float pale=clamp(.15+.55*z+.30*smoothstep(.6,1.6,size),0.,1.),top0=max(tint.r,max(tint.g,tint.b));vec3 deep=gold>.5?PG*vec3(1.,.80,.46):top0*pow(tint/top0,vec3(1.5)),c=mix(deep,tint,pale);heart=mix(c,mix(tint,PW,gold>.5?.12:.62),pale*(1.-soft));
 float light=kind==0.?.35+.75*tw:kind==1.?.55+.75*tw:kind==2.?.35+2.4*flash:kind==4.?.45+.75*tw:0.;
 float px=uSize.y,sp=max(size*uPx,.55);light*=min(1.,size*uPx/.55)*mix(1.,.30,soft)/pow(big,.16);
 vec2 dir=(a-b)*px;float len=length(dir);dir=len>.01?dir/len:vec2(1.,0.);len=min(len,px*.16);
 if(kind==2.)len*=.25;if(kind==4.)len*=.5;
 if(kind==3.){float turn=uTime*(2.+5.*h2)+h3*50.,face=abs(cos(turn));light=.18+2.1*pow(face,9.);float an=h3*TAU+uTime*(h2-.5)*1.6;dir=vec2(cos(an),sin(an));len=sp*mix(1.,4.5,abs(sin(turn*.7+1.)));}
 float reach=kind==2.?sp*(2.+9.*flash):sp*mix(3.6,2.6,soft);box=vec2(len*.5+reach,reach);core=sp;vec2 centre=mix(a,b,kind==3.?0.:.5)*px;if(kind==3.)centre=a*px;
 q=corner*box;box=vec2(len*.5,flash);vec2 p=centre+dir*q.x+vec2(-dir.y,dir.x)*q.y;
 light/=kind==3.?1.:sqrt(1.+len/(sp*7.));
 vec2 raw=centre/px;float asp=uSize.x/uSize.y;
 /* Light: the colour and strength of what glows around it in the tunnel. Depth: nothing in front of it, and the same dark as the walls far away */
 vec2 uv=vec2(raw.x/asp+.5,.5-raw.y);vec3 L=textureLod(uScene,uv,3.5).rgb*.75+textureLod(uScene,uv,5.5).rgb*.9;float lum=dot(L,vec3(.3,.5,.2)),top=max(L.r,max(L.g,L.b));
 c=mix(c,L/max(top,.02),clamp(top*2.2,0.,1.)*(gold>.5?.0:kind==2.?.35:.60));light*=.48+2.7*lum+2.2*dot(textureLod(uScene,vec2(.5),8.).rgb,vec3(.33));
 float wallN=textureLod(uDepth,uv,0.).r*26.;light*=smoothstep(-.12,.05,wallN-n);
 float R0=length(a/zoom-end);light*=mix(1.,smoothstep(.03,.24,R0),calm());
 vec2 dk=dark(o);light*=DUST*(gold>.5?1.6+2.4*uGlint:1.)*smoothstep(dk.x+.02,dk.y+.035,length(a/zoom-end*calm()))*(1.-smoothstep(.985,1.,z));
 /* Each comes into sight at a depth of its own: far away the tunnel stays clear, nearer there are more and more */
 float born=.80*fract(h2*53.1+h4*19.7);light*=smoothstep(born,born+.14,z);
 /* Nothing beyond the dark end shows beside it when a bend folds the tunnel behind its own wall */
 float last=uMode<.5||uMode>6.5?99.:uMode<1.5?9.:uMode<3.5?10.:uMode<4.5?15.:99.;light*=smoothstep(last,last*.72,n);
 float e=length(raw/vec2(asp*.5,.5)),vg=smoothstep(.55,1.4,e);light*=1.-.94*vg*(.45+.55*vg);
 light*=picture(length(raw),asp,o);
 col=vec4(c,light);if(n<.06||light<.004)p=vec2(9e5);gl_Position=vec4(p/uSize*2.*vec2(1.,-1.),0.,1.);}
"""

    /** A particle's light: a tiny core in a soft halo, a streak at speed, a flare or a sliver; the larger, the softer. */
    private const val DUST_LIGHT = """
in vec2 q;in vec4 col;flat in vec3 heart;flat in float kind;flat in vec2 box;flat in float core,soft,gold;out vec4 outColor;uniform vec2 uSize;uniform float uOpening;

void main(){float dx=max(abs(q.x)-box.x,0.),d=length(vec2(dx,q.y)),a,point=0.;
 if(kind==4.){a=smoothstep(core+.5,core-.5,max(dx,abs(q.y)));}
 else if(kind==3.){a=smoothstep(core*.55+.6,core*.55-.4,abs(q.y)*(1.)+0.*dx)*smoothstep(1.2,0.,dx);}
 else{point=smoothstep(core+.55,core-.55,d)*(1.-soft);a=mix(.26*exp(-d*d/(core*core*3.4)),exp(-d*d/(core*core*.95)),soft);}
 /* A streak is brightest at its head */
 if(kind<1.5&&box.x>1.){float head=mix(.25,1.25,clamp(q.x/box.x*.5+.5,0.,1.));a*=head;point*=head;}
 if(kind==2.){/* A flare is round: no rays, so nothing reads as a cross */
  a+=box.y*.55*exp(-d/(core*1.7));point*=1.+box.y;}
 vec3 c=1.-exp(-1.35*(col.rgb*a+heart*point)*col.a);vec2 raw=(gl_FragCoord.xy-uSize*.5)*vec2(1.,-1.)/uSize.y;outColor=vec4(c*mix(1.,.36,soft)*pow(${TunnelText.DUST},min(1.,1.6*textShade(raw,uText,uOpening))),0.);
 /* A glint covers what lies under it (blend ONE, ONE_MINUS_SRC_ALPHA); every other particle only adds its light */
 if(gold>.5)outColor.a=min(1.,max(outColor.r,max(outColor.g,outColor.b))*.9);}
"""
}
