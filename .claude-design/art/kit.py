# Transporter 3D art kit. blender -b -P kit.py -- <outdir> <px> <samples> [asset ...]
import bpy, bmesh, math, sys, random
from mathutils import Vector, Matrix
A=sys.argv[sys.argv.index('--')+1:]; OUT,PX,SPP=A[0],int(A[1]),int(A[2]); ONLY=A[3:]
def lin(h):
    h=h.lstrip('#'); f=lambda c:c/12.92 if c<=.04045 else ((c+.055)/1.055)**2.4
    return tuple(f(int(h[i:i+2],16)/255) for i in(0,2,4))+(1,)
C=dict(white='#F4F6FA',blue='#1A5FE0',navy='#12264A',sky='#8DB9F7',glass='#1C2B45',tyre='#232A38',yellow='#FFC32B',orange='#FF8A3D',
 red='#E5484D',green='#3FA66A',leaf='#62BE7C',dleaf='#2E8A58',grass='#A9DDA0',sand='#F1DDB6',rock='#B9A08C',rock2='#9C8474',trunk='#8A5A3C',
 road='#5C6980',cream='#FFF3D6',s1='#6B3F2A',s2='#8C5636',s3='#4E2D20',hair='#1D1512',water='#6FB6F5',pink='#F28FA5',grey='#C9D2E0',purple='#7C5CD6')
M={}
def mat(n):
    if n in M: return M[n]
    m=bpy.data.materials.new(n); m.use_nodes=True; b=m.node_tree.nodes['Principled BSDF']
    b.inputs['Base Color'].default_value=lin(C[n]); b.inputs['Roughness'].default_value={'glass':.12,'water':.25,'white':.35,'blue':.38,'yellow':.4}.get(n,.6)
    if n in('white','blue','yellow'): b.inputs['Coat Weight'].default_value=.25
    M[n]=m; return m
def reset():
    for o in list(bpy.data.objects): bpy.data.objects.remove(o,do_unlink=True)
    for m in list(bpy.data.meshes): bpy.data.meshes.remove(m)
def fin(o,m,smooth=True):
    o.data.materials.clear(); o.data.materials.append(mat(m))
    if smooth:
        for p in o.data.polygons: p.use_smooth=True
    return o
def bev(o,r,s=5):
    if r: d=o.modifiers.new('b','BEVEL'); d.width=r; d.segments=s; d.limit_method='ANGLE'; d.harden_normals=False
    return o
def box(m,loc,size,r=.05,rot=(0,0,0)):
    bpy.ops.mesh.primitive_cube_add(size=1,location=loc,rotation=rot); o=bpy.context.object; o.scale=size
    bpy.ops.object.transform_apply(location=False,rotation=False,scale=True); return bev(fin(o,m),r)
def cyl(m,loc,r,h,rot=(0,0,0),b=.03,r2=None,v=48):
    bpy.ops.mesh.primitive_cone_add(vertices=v,radius1=r,radius2=r if r2 is None else r2,depth=h,location=loc,rotation=rot)
    return bev(fin(bpy.context.object,m),b,4)
def sph(m,loc,s,rot=(0,0,0)):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=40,ring_count=24,radius=1,location=loc,rotation=rot); o=bpy.context.object
    o.scale=s if hasattr(s,'__len__') else(s,)*3; return fin(o,m)
def tor(m,loc,R,r,rot=(0,0,0)):
    bpy.ops.mesh.primitive_torus_add(major_radius=R,minor_radius=r,location=loc,rotation=rot,major_segments=64,minor_segments=20); return fin(bpy.context.object,m)
def blob(sx,sy,x=0,y=0,z=.004,a=.42):
    bpy.ops.mesh.primitive_plane_add(size=2,location=(x,y,z)); o=bpy.context.object; o.scale=(sx,sy,1); n='blob%g'%a
    if n not in M:
        m=bpy.data.materials.new(n); m.use_nodes=True; t=m.node_tree; t.nodes.clear(); N=t.nodes.new; tc=N('ShaderNodeTexCoord'); g=N('ShaderNodeTexGradient'); g.gradient_type='SPHERICAL'; cr=N('ShaderNodeMapRange'); cr.interpolation_type='SMOOTHSTEP'; cr.inputs['To Max'].default_value=a; cr.inputs['From Max'].default_value=.75; tr=N('ShaderNodeBsdfTransparent'); em=N('ShaderNodeEmission'); em.inputs[0].default_value=lin('#1B2E55'); mx=N('ShaderNodeMixShader'); out=N('ShaderNodeOutputMaterial'); L=t.links.new; L(tc.outputs['Object'],g.inputs[0]); L(g.outputs['Factor'],cr.inputs['Value']); L(cr.outputs['Result'],mx.inputs[0]); L(tr.outputs[0],mx.inputs[1]); L(em.outputs[0],mx.inputs[2]); L(mx.outputs[0],out.inputs[0]); M[n]=m
    o.data.materials.append(M[n]); o.visible_diffuse=o.visible_glossy=o.visible_shadow=False; o['blob']=1; return o
def limb(m,a,b,r,r2=None):
    a,b=Vector(a),Vector(b); d=b-a; q=d.to_track_quat('Z','Y').to_euler(); r2=r2 or r
    return [cyl(m,(a+b)/2,r,d.length,q,0,r2,24),sph(m,a,r),sph(m,b,r2)]
def grid(m,f,nu,nv,wrap=False,cap=False):
    me=bpy.data.meshes.new('g'); vs=[f(i/(nu if wrap else nu-1),j/(nv-1)) for j in range(nv) for i in range(nu)]; fs=[]
    for j in range(nv-1):
        for i in range(nu if wrap else nu-1):
            k=(i+1)%nu; fs.append((j*nu+i,j*nu+k,(j+1)*nu+k,(j+1)*nu+i))
    if cap: fs+= [tuple(range(nu))[::-1],tuple((nv-1)*nu+i for i in range(nu))]
    me.from_pydata(vs,[],fs); me.update(); o=bpy.data.objects.new('g',me); bpy.context.collection.objects.link(o); return fin(o,m)
def group(objs,loc=(0,0,0),rz=0,s=1):
    e=bpy.data.objects.new('e',None); bpy.context.collection.objects.link(e)
    for o in objs:
        if o.parent is None: o.parent=e
    e.location=loc; e.rotation_euler[2]=rz; e.scale=(s,)*3; return e
def new(fn,*a,loc=(0,0,0),rz=0,s=1,**k):
    b=set(bpy.data.objects); fn(*a,**k); return group([o for o in bpy.data.objects if o not in b],loc,rz,s)
def se(t,n): c=math.cos(t); s=math.sin(t); return math.copysign(abs(c)**(2/n),c),math.copysign(abs(s)**(2/n),s)
sm=lambda a,b,x:(lambda t:t*t*(3-2*t))(max(0,min(1,(x-a)/(b-a))))
# ---- car: faces +x
def car(body='white',rack=True):
    L=2.05
    def f(u,v):
        x=-L*math.cos(math.pi*v); k=max(0,1-abs(x/L)**5)**(1/3.2)
        top=.98-.20*sm(.55,2.0,x)-.05*sm(-1.3,-2.05,x); c=(.24+top)/2; h=(top-.24)/2; y,z=se(2*math.pi*u,3.4)
        return (x,.9*y*(.74+.26*k)*(k>0 and k**.3),c+h*z*k**.55)
    b=grid(body,f,72,60,True)
    for sx in(-1.22,1.26):
        cyl('tyre',(sx,0,.36),.445,1.5,(math.pi/2,0,0),0)
        for sy in(-1,1):
            cyl('tyre',(sx,sy*.79,.36),.36,.25,(math.pi/2,0,0),.07); cyl('grey',(sx,sy*.9,.36),.2,.08,(math.pi/2,0,0),.03); cyl(body,(sx,sy*.945,.36),.07,.04,(math.pi/2,0,0),.015)
            grid(body,lambda u,v,sx=sx,sy=sy:(lambda a,b:(sx+(.445+.05*math.cos(b))*math.cos(a),sy*.80+.075*math.sin(b),.36+(.445+.05*math.cos(b))*math.sin(a)))(-.12+(math.pi+.24)*v,2*math.pi*u),16,40,True)
    def cab(th,t,off=0):
        e=t**1.5; x0=-1.62+.72*e; x1=1.02-.92*e; hy=.80-.17*e; cx,cy=se(th,4.2); z=.84+.70*t
        n=Vector((math.cos(th),math.sin(th),.35)).normalized()*off
        return ((x0+x1)/2+(x1-x0)/2*cx+n.x,hy*cy+n.y,z+n.z)
    def shell(u,v):
        if v<=.8: return cab(2*math.pi*u,v/.8)
        w=(v-.8)/.2; a=w*math.pi/2; p=cab(2*math.pi*u,1); q=.12+.88*math.cos(a); return (-.40+(p[0]+.40)*q,p[1]*q,1.54+.10*math.sin(a))
    grid(body,shell,120,40,True,True)
    def win(a0,a1,t0,t1):
        def g(u,v):
            p,q=2*u-1,2*v-1; k=.16; p2=p*math.sqrt(1-k*q*q); q2=q*math.sqrt(1-k*p*p)
            return cab(a0+(a1-a0)*(p2+1)/2,t0+(t1-t0)*(q2+1)/2,.014)
        grid('glass',g,36,18)
    # angles measured on the superellipse: front ~0, side ~pi/2
    win(-.70,.70,.10,.93); win(math.pi-.66,math.pi+.66,.16,.92)
    for s in(1,-1): win(s*.98,s*1.55,.16,.9); win(s*1.63,s*2.2,.16,.9)
    for s in(1,-1):
        sph('cream',(1.86,s*.56,.68),(.13,.17,.085),(0,.15,-s*.35)); sph('red',(-1.93,s*.58,.76),(.08,.16,.075),(0,0,s*.35))
        sph(body,(.62,s*.93,1.0),(.09,.13,.075)); box('grey',(-.35,s*.905,.80),(.2,.03,.035),.012); 
    box('tyre',(1.975,0,.42),(.08,.8,.1),.04); box('white',(1.995,0,.57),(.05,.34,.1),.02)
    blob(2.75,1.5)
    if rack:
        for s in(1,-1): limb('navy',(-.85,s*.42,1.7),(.05,s*.42,1.7),.025)
        box('yellow',(-.62,.02,1.86),(.42,.72,.28),.08); box('blue' if body!='blue' else 'orange',(-.13,.08,1.83),(.42,.56,.22),.07); box('orange' if body!='blue' else 'white',(-.55,-.02,2.06),(.36,.44,.14),.06)
def suitcase(m='yellow',b='navy'):
    blob(.6,.42)
    box(m,(0,0,.5),(.62,.32,.78),.11); [box(b,(0,-.165,.5+z),(.50,.03,.03),.012) for z in(-.18,0,.18)]
    for s in(-.2,.2): limb('grey',(s*.7,.02,.85),(s*.7,.02,1.13),.022); sph('tyre',(s,0,.08),.07)
    limb(b,(-.14,.02,1.15),(.14,.02,1.15),.04)
def person(shirt='blue',legs='navy',skin='s1',hair='short',kaftan=False,wave=False,bag=None):
    blob(.55,.5)
    for s in(-1,1):
        limb(legs,(s*.11,0,.72),(s*.12,0,.14),.095,.08); sph('white' if not kaftan else 'trunk',(s*.12,-.05,.07),(.085,.15,.075))
    if kaftan: cyl(shirt,(0,0,.82),.27,.82,(0,0,0),.05,.17); sph(shirt,(0,0,1.22),(.215,.16,.12))
    else: cyl(shirt,(0,0,.99),.195,.52,(0,0,0),.06,.2); sph(shirt,(0,0,1.2),(.225,.165,.13)); sph(shirt,(0,0,.76),(.195,.165,.1))
    for s in(-1,1):
        up=wave and s==1; a=(s*.22,0,1.21); e=(s*.40,-.03,1.36) if up else(s*.29,-.02,.98); h=(s*.42,-.06,1.66) if up else(s*.27,-.12,.76)
        limb(shirt,a,e,.075,.065); limb(shirt if kaftan else skin,e,h,.06,.05); sph(skin,h,.068)
    limb(skin,(0,0,1.28),(0,0,1.42),.075); sph(skin,(0,0,1.60),(.205,.2,.225))
    for s in(-1,1): sph(skin,(s*.2,0,1.59),(.035,.045,.055)); sph('hair',(s*.075,-.192,1.62),(.021,.014,.028))
    if hair=='short': sph('hair',(0,.035,1.66),(.215,.2,.2))
    if hair=='afro': sph('hair',(0,.08,1.74),(.30,.24,.25))
    if hair=='bun': sph('hair',(0,.035,1.66),(.217,.2,.2)); sph('hair',(0,.06,1.93),.125)
    if hair=='gele': sph('orange',(0,.05,1.76),(.25,.22,.17)); sph('orange',(.12,.03,1.92),(.2,.09,.13),(0,.5,0)); sph('yellow',(-.1,.03,1.90),(.16,.08,.11),(0,-.5,0))
    if hair=='cap': sph('hair',(0,.035,1.64),(.212,.2,.2)); cyl('red',(0,.01,1.80),.205,.17,(-.08,0,0),.05,.17)
    if bag: box(bag,(0,.23,1.05),(.32,.2,.42),.08)
def tree(k=0,h=1):
    c=('leaf','green','dleaf')[k%3]; cyl('trunk',(0,0,.3*h),.07,.6*h,b=0,r2=.055); sph(c,(0,0,.95*h),(.42,.42,.46*h)); sph(c,(.2,-.12,.78*h),.27); sph(c,(-.2,.08,.80*h),.26)
def palm(h=1.5):
    p=Vector((0,0,0))
    for i in range(6): q=Vector((.05*i*i*.35,0,h*(i+1)/6)); limb('trunk',p,q,.07-.005*i); p=q
    for a in range(8):
        t=a*math.pi/4; 
        def f(u,v,t=t): r=.95*v; w=.13*math.sin(math.pi*min(1,v*.93+.07))*(2*u-1); z=.32*math.sin(v*2.2)-.55*v*v-abs(2*u-1)*.05; return (p.x+r*math.cos(t)-w*math.sin(t),r*math.sin(t)+w*math.cos(t),p.z+z)
        o=grid('dleaf' if a%2 else 'green',f,7,14); o.modifiers.new('s','SOLIDIFY').thickness=.03
    for a in range(3): sph('orange',(p.x+.1*math.cos(a*2.1),.1*math.sin(a*2.1),p.z-.07),.075)
def zuma(s=1):
    def f(u,v):
        t=2*math.pi*u; r=(1-max(0,v)**4.2)**.55; n=1+.05*math.sin(3*t+1)+.035*math.sin(7*t+2.*v); x,y=se(t,2.6); return (1.55*x*r*n+.15*v,1.05*y*r*n,1.95*v**.9)
    grid('rock',f,120,50,True)
    for i,a in enumerate((-2.35,-2.0,-1.72,-1.42,-1.1,-.72,-.4)):
        def g(u,v,a=a,i=i): w=.05*(1-v*.4); q=f(((a+w*(u-.5)*2*(1+.4*math.sin(v*9+i)))/(2*math.pi))%1,.20+(.60+.1*math.sin(i*2.3))*v); return (q[0]*1.008,q[1]*1.008-.008,q[2]+.004)
        grid('rock2',g,5,30)
def slab(m='grass',r=2.3,h=.35,sx=1,sy=1):
    blob(3.1,3.0,0,0,-.66,.5)
    o=cyl(m,(0,0,-h/2),r,h,b=.13,v=96); o.scale=(sx,sy,1); u=cyl('sand',(0,0,-h-.12),r*.96,.34,b=.16,r2=r*.985,v=96); u.scale=(sx,sy,1)
def road(pts,w=.42,z=.02,dash=True):
    n=70; P=[]
    for i in range(n+1):
        t=i/n*(len(pts)-1); k=min(int(t),len(pts)-2); f=t-k; g=lambda j:Vector(pts[max(0,min(len(pts)-1,j))]); a,b,c,d=g(k-1),g(k),g(k+1),g(k+2)
        P.append(.5*((2*b)+(c-a)*f+(2*a-5*b+4*c-d)*f*f+(3*b-a-3*c+d)*f**3))
    def f(u,v,w=w,z=z): i=min(int(v*n+.5),n); d=(P[min(i+1,n)]-P[max(i-1,0)]).normalized(); q=P[i]; o=(2*u-1)*w; return (q.x-d.y*o,q.y+d.x*o,z)
    grid('road',f,3,n+1)
    if dash:
        for s in range(0,n-3,6): grid('white',lambda u,v,s=s:f(u,(s+3*v)/n,.03,z+.012),2,4)
def pin(m='blue'):
    blob(.62,.5)
    def f(u,v):
        t=2*math.pi*u
        if v<.45: k=v/.45; r=.02+.60*k**.8; z=.0+.95*k
        else: a=(v-.45)/.55; b=-.42+a*(math.pi/2+.42); r=.68*math.cos(b); z=1.225+.68*math.sin(b)
        return (r*math.cos(t),r*math.sin(t),z)
    o=grid(m,f,64,60,True); o.modifiers.new('s','SMOOTH').iterations=6
    d=Vector((.62,-.62,.42)).normalized(); c=Vector((0,0,1.25)); cyl('white',c+d*.60,.33,.22,d.to_track_quat('Z','Y').to_euler(),.06)
def house(m='cream',rf='orange',h=.6): box(m,(0,0,h/2),(.7,.6,h),.03); o=cyl(rf,(0,0,h+.17),.62,.36,(0,0,math.pi/4),.02,.08,4); [setattr(p,'use_smooth',False) for p in o.data.polygons]; box('trunk',(0,-.3,.18),(.16,.04,.34),.015); box('sky',(.355,0,h*.55),(.03,.2,.2),.01)
def tower(m,h,w=.5): box(m,(0,0,h/2),(w,w,h),.04); [box('sky',(0,-w/2,.25+z*.24),(w*.7,.03,.1),.01) for z in range(int((h-.3)/.24))]; [box('sky',(w/2,0,.25+z*.24),(.03,w*.7,.1),.01) for z in range(int((h-.3)/.24))]
R=math.radians
# ---- assets
def a_car(): new(car,'white')
def a_car_blue(): new(car,'blue')
def a_group():
    new(car,'white',loc=(.75,.75,0),rz=R(-42)); new(person,'orange','navy','s1','afro',loc=(-1.7,.2,0),rz=R(20),wave=True)
    new(suitcase,'blue','white',loc=(-2.2,-.2,0),rz=R(20),s=.8); new(person,'blue','sand','s2','short',loc=(-.9,-.75,0),rz=R(35),bag='yellow'); new(person,'yellow','yellow','s3','gele',kaftan=True,loc=(-.05,-1.45,0),rz=R(45)); new(suitcase,'red','white',loc=(.55,-1.75,0),rz=R(35),s=.75)
def a_wait():
    new(person,'yellow','navy','s1','bun',wave=True,bag='blue',rz=R(32)); new(suitcase,'orange','white',loc=(.62,-.15,0),rz=R(30),s=.85)
    new(tree,1,1.7,loc=(1.25,1.15,0),s=1.1); cyl('white',(-.95,.1,.95),.04,1.9); box('blue',(-.95,.06,1.72),(.66,.08,.46),.07,(0,0,R(38))); blob(.35,.3,-.95,.1)
def a_driver(): new(person,'white','white','s3','cap',kaftan=True,wave=True,loc=(-1.25,-1.15,0),rz=R(35),s=1.12); new(car,'blue',loc=(.6,.5,0),rz=R(-42))
def a_abuja():
    slab(); new(zuma,loc=(-.35,.75,0),s=.95); road([(2.2,.35,0),(1.3,-.5,0),(.2,-1.0,0),(-1.0,-.95,0),(-1.95,-1.05,0)],.27); new(car,'blue',loc=(.35,-.96,.02),rz=R(192),s=.27)
    [new(tree,i,s,loc=(x,y,0),s=.6) for i,(x,y,s) in enumerate([(1.5,.9,1),(1.15,1.35,1.2),(-1.75,-.25,1),(-.6,-1.75,.9),(1.35,-1.35,1),(1.85,.75,.8)])]
def a_lokoja():
    slab(); 
    def riv(u,v): x=-2.27+4.54*v; w=.62+.12*math.sin(v*5); y=.25*math.sin(v*4.2)-.1+(2*u-1)*w; k=math.hypot(x,y); 
    pts=lambda u,v:(lambda x:(x,max(-math.sqrt(max(0,2.27**2-x*x)),min(math.sqrt(max(0,2.27**2-x*x)),.28*math.sin(v*4.2)-.1+(2*u-1)*(.62+.1*math.sin(v*5)))),.012))(-2.27+4.54*v)
    grid('water',pts,20,60)
    box('grey',(0,0,.46),(.62,3.5,.1),.03); box('road',(0,0,.52),(.46,3.48,.03),.0); [box('white',(0,-1.5+i*.5,.54),(.04,.22,.01),0) for i in range(7)]
    for y in(-.62,.62): [box('white',(s*.33,y,.75),(.09,.12,1.6),.03) for s in(-1,1)]; box('white',(0,y,1.42),(.7,.1,.1),.03); [limb('white',(s*.33,y,1.5),(s*.31,y+d,.5),.014) for s in(-1,1) for d in(-.95,-.6,-.3,.3,.6,.95)]
    new(car,'white',loc=(.02,-.2,.54),rz=R(-90),s=.2)
    [new(tree,i,s,loc=(x,y,0),s=.55) for i,(x,y,s) in enumerate([(-1.2,1.3,1),(1.25,1.25,1.2),(-1.3,-1.35,.9),(1.2,-1.45,1),(-.8,1.75,1)])]; new(house,loc=(-1.0,-1.2+.0,0) if 0 else(.95,-1.05,0),s=.6)
def a_lagos():
    slab(); [new(tower,m,h,w,loc=(x,y,0)) for m,h,w,x,y in[('white',2.3,.55,-.5,.8),('sky',1.7,.5,.25,1.0),('cream',1.25,.5,-1.15,.55),('blue',1.45,.42,.85,.65)]]
    road([(2.2,-.2,0),(.9,-.45,0),(-.5,-.55,0),(-2.2,-.35,0)],.3); new(car,'yellow',loc=(.5,-.5,.02),rz=R(188),s=.29); new(car,'white',loc=(-1.05,-.5,.02),rz=R(178),s=.27)
    new(palm,1.5,loc=(-1.0,-1.35,0),s=.72); new(palm,1.3,loc=(1.0,-1.35,0),s=.72); new(tree,1,1,loc=(1.6,.35,0),s=.55)
def a_town():
    slab(); [new(house,m,r,loc=(x,y,0),rz=R(a)) for m,r,x,y,a in[('cream','orange',-.9,.75,8),('white','red',.15,1.05,-5),('sky','navy',1.1,.55,-12)]]
    road([(2.2,-.55,0),(.9,-.4,0),(-.6,-.7,0),(-2.1,-.55,0)],.29); new(car,'white',loc=(.55,-.45,.02),rz=R(195),s=.28); [new(tree,i,s,loc=(x,y,0),s=.6) for i,(x,y,s) in enumerate([(-1.65,.35,1),(.55,1.7,1),(-.4,1.75,1.3),(1.2,-1.35,1),(-1.0,-1.5,.9)])]
def a_pin(): new(pin,'blue'); 
def a_pin_go(): new(pin,'orange')
def a_calendar():
    def f():
        blob(1.15,.6)
        box('white',(0,0,.8),(1.5,.34,1.4),.14); box('blue',(0,-.01,1.32),(1.52,.38,.42),.12); [limb('grey',(x,-.1,1.42),(x,-.1,1.70),.055) for x in(-.4,.4)]
        for r in range(3):
            for c in range(4): box('yellow' if(r,c)==(1,2) else 'grey',(-.48+c*.32,-.18,.88-r*.27),(.2,.05,.17),.035)
    new(f,rz=R(28))
def a_seat():
    def f(): blob(.95,.95); box('blue',(0,-.1,.48),(1.05,1.1,.34),.15); box('blue',(0,.48,1.08),(1.0,.32,1.2),.15,(-.14,0,0)); box('sky',(0,-.13,.62),(.62,.8,.14),.07); box('sky',(0,.31,1.05),(.6,.1,.8),.05,(-.14,0,0)); box('yellow',(0,.62,1.83),(.58,.24,.36),.11,(-.14,0,0)); [limb('grey',(x,.57,1.55),(x,.6,1.75),.035) for x in(-.14,.14)]; box('navy',(0,-.05,.2),(.8,.8,.2),.06)
    new(f,rz=R(35))
def a_wheel():
    def f():
        tor('navy',(0,0,0),.8,.13); cyl('blue',(0,0,.03),.29,.2,b=.08); cyl('yellow',(0,0,.14),.12,.06,b=.025)
        for a in(0,180,270): o=box('grey',(.5*math.cos(R(a)),.5*math.sin(R(a)),0),(.52,.17,.1),.04,(0,0,R(a)))
    e=new(f,loc=(0,0,1)); e.rotation_euler=(R(62),0,R(38))
def a_ticket():
    def f():
        def slabt(m,x0,x1,y): box(m,((x0+x1)/2,y,.55),(x1-x0,.12,.98),.05)
        slabt('blue',-.95,.38,0); slabt('yellow',.42,.95,0)
        [cyl('white',(.40,-.0,z),.09,.2,(math.pi/2,0,0),0) for z in()]
        box('white',(-.32,-.075,.78),(.9,.03,.11),.012); box('sky',(-.45,-.075,.56),(.64,.03,.08),.012); box('sky',(-.55,-.075,.34),(.44,.03,.08),.012); [box('navy',(.58+i*.075,-.075,.55),(.03+.015*(i%2),.03,.62),.004) for i in range(4)]
    e=new(f,loc=(0,0,.15),s=1.1); e.rotation_euler=(0,R(-10),R(30))
def a_search():
    def f(): tor('blue',(0,0,1.15),.55,.13,(math.pi/2,0,0)); cyl('sky',(0,0,1.15),.5,.07,(math.pi/2,0,0),.02); limb('yellow',(.47,0,.68),(.85,0,.30),.14)
    new(f,rz=R(28))
def a_suitcase(): new(suitcase,'orange','white',rz=R(28)); new(suitcase,'blue','white',loc=(.62,.35,0),rz=R(18),s=.75)
# side-on layers for the rolling header
def a_side_car(): new(car,'blue')
def a_side_rock(): new(zuma,s=1.4); [new(tree,i,s,loc=(x,-1.6,0),s=.7) for i,(x,s) in enumerate([(-2.3,1),(-1.7,.8),(1.9,1.1),(2.5,.8)])]
def a_side_trees(): [new(tree,i,s,loc=(x,y,0)) for i,(x,y,s) in enumerate([(-2.6,0,1),(-1.7,.4,1.3),(1.5,.2,1.1)])]; new(palm,1.9,loc=(0,0,0)); new(palm,1.5,loc=(2.6,0,0))
def a_side_town(): [new(house,m,r,loc=(x,0,0),s=1.3) for m,r,x in[('cream','orange',-1.6),('white','red',-.2),('sky','navy',1.3)]]; new(tree,1,1.1,loc=(2.4,0,0)); new(tree,0,1.2,loc=(-2.6,.2,0))
def bus(body='white',band='yellow'):
    blob(3.0,1.6)
    box(body,(0,0,1.12),(4.3,1.72,1.62),.3); box(body,(.12,0,.78),(4.5,1.7,.9),.26); box(band,(-.02,0,.78),(4.2,1.735,.16),.05)
    for sx in(-1.35,1.4):
        for sy in(-1,1): cyl('tyre',(sx,sy*.76,.36),.36,.27,(math.pi/2,0,0),.07); cyl('grey',(sx,sy*.88,.36),.2,.08,(math.pi/2,0,0),.03)
    for sy in(-1,1):
        for x in(-1.5,-.55,.4): box('glass',(x,sy*.855,1.42),(.8,.05,.5),.02)
        box('glass',(1.3,sy*.855,1.40),(.7,.05,.5),.02); sph('cream',(2.33,sy*.58,.78),(.07,.17,.1)); sph('red',(-2.15,sy*.66,.85),(.06,.1,.16)); sph(body,(1.75,sy*.95,1.3),(.07,.1,.13))
    o=box('glass',(2.13,0,1.42),(.07,1.42,.58),.03,(0,-.1,0)); box('glass',(-2.13,0,1.42),(.06,1.3,.5),.03); box('tyre',(2.34,0,.52),(.08,1.2,.14),.05)
    box('yellow',(-1.2,.1,2.05),(.7,.8,.26),.08); box('blue',(-.4,-.1,2.03),(.6,.7,.22),.07); box('orange',(.35,.1,2.02),(.5,.6,.2),.06)
def a_bus(): new(bus)
def a_away(): new(car,'blue',rz=R(126))
def a_mail():
    def f():
        blob(.95,.34); box('cream',(0,0,.72),(1.7,.2,1.14),.09)
        def flap(u,v): return ((-.8+1.6*u)*(1-v),-.112-.03*v,1.25-.62*v)
        o=grid('blue',flap,12,12); o.modifiers.new('s','SOLIDIFY').thickness=.05
        cyl('yellow',(0,-.17,.62),.17,.08,(math.pi/2,0,0),.03)
    new(f,rz=R(28))
def a_key():
    def f():
        tor('yellow',(0,0,1.45),.40,.15,(math.pi/2,0,0)); limb('yellow',(0,0,1.0),(0,0,.12),.12); [box('yellow',(.24,0,z),(.36,.2,.15),.05) for z in(.2,.5)]; sph('blue',(0,-.02,1.45),(.2,.12,.2)); blob(.5,.3)
    new(f,rz=R(28))
def a_idcard():
    def f():
        blob(.98,.3); box('white',(0,0,.72),(1.8,.14,1.16),.1); box('green',(0,-.03,1.17),(1.8,.12,.26),.06); box('sky',(-.48,-.08,.62),(.56,.05,.62),.06); sph('s2',(-.48,-.12,.70),(.13,.05,.15)); sph('hair',(-.48,-.115,.79),(.135,.05,.09)); sph('blue',(-.48,-.12,.42),(.2,.05,.13))
        [box('grey',(.32+d,-.08,z),(w,.04,.08),.015) for d,z,w in((0,.84,.72),(-.08,.64,.56),(-.02,.44,.68))]
    new(f,rz=R(28))
def a_station():
    slab(r=1.7); [cyl('white',(x,y,.65),.05,1.3) for x in(-.95,.5) for y in(.95,.25)]; box('blue',(-.22,.6,1.36),(1.85,1.05,.14),.06); box('yellow',(-.22,.45,.32),(1.2,.3,.12),.04); road([(1.65,-.6,0),(0,-.62,0),(-1.65,-.6,0)],.33); new(bus,loc=(.15,-.62,.02),rz=R(180),s=.32); new(tree,1,1.1,loc=(1.15,.75,0),s=.6)
def a_market():
    slab(r=1.7)
    for x,y,a,b in((-.55,.35,'red','white'),(.65,.0,'yellow','white')):
        box('trunk',(x,y-.1,.3),(.95,.6,.5),.04); [cyl('white',(x+i,y+j,.62),.035,1.24) for i in(-.45,.45) for j in(-.35,.35)]
        for i in range(5): box(a if i%2==0 else b,(x-.44+i*.22,y-.06,1.27),(.21,.95,.09),.03,(.22,0,0))
        [sph(c,(x-.3+i*.2,y-.22,.62),.10) for i,c in enumerate(('orange','green','red','yellow'))]
    new(tree,0,1.2,loc=(-.9,1.05,0),s=.65); new(tree,2,1,loc=(1.1,.95,0),s=.6); sph('orange',(-.1,-1.0,.13),.13); sph('orange',(.15,-1.05,.13),.13); sph('green',(.02,-.85,.13),.13)
def a_junction():
    slab(r=1.7); road([(1.65,-.1,0),(0,0,0),(-1.65,-.1,0)],.3); road([(.05,1.62,0),(0,0,0),(.05,-1.62,0)],.3,.026); new(car,'yellow',loc=(-.85,-.05,.03),rz=R(180),s=.22); new(car,'white',loc=(.03,.95,.03),rz=R(90),s=.2)
    cyl('white',(.75,-.75,.6),.045,1.2); box('green',(.75,-.8,1.08),(.85,.07,.3),.05,(0,0,R(30))); [new(tree,i,s,loc=(x,y,0),s=.6) for i,(x,y,s) in enumerate([(-.95,.9,1.1),(.95,.85,1),(-.9,-.95,.9)])]
def a_trip():
    box('grass',(9.6,.2,-.2),(48,17,.4),.05); [cyl('leaf',(x,y,-.1+.012*i),r,.5,b=.2,v=96) for i,(x,y,r) in enumerate(((-5,8.4,3.4),(3.6,8.9,2.6),(8.2,8.6,3.6),(15,8.8,3.2),(24,8.5,3.6)))]
    road([(-7,-1.0,0),(-2,-.95,0),(4.5,-.85,0),(9.5,-.95,0),(15,-.9,0),(20,-.9,0),(27,-1.0,0)],.62)
    new(zuma,loc=(-.45,4.3,0),s=1.2); new(house,loc=(-3.4,6.4,0),s=1.1); new(house,'white','red',loc=(-2.3,7.0,0)); new(palm,2.0,loc=(-2.4,.75,0))
    [new(house,m,r,loc=(x,y,0),rz=R(a),s=z) for m,r,x,y,a,z in(('cream','orange',7.0,3.2,8,1.6),('white','red',8.9,4.2,-6,1.7),('sky','navy',10.9,3.1,-10,1.6),('cream','red',12.5,4.6,5,1.4),('white','orange',5.9,5.4,4,1.3))]
    [cyl('white',(x,y,.8),.05,1.6) for x in(8.6,10.4) for y in(.6,1.4)]; box('blue',(9.5,1.0,1.66),(2.3,1.2,.14),.06); new(person,'orange','navy','s1','afro',loc=(8.95,.35,0),rz=R(5),wave=True); new(person,'sky','navy','s2','short',loc=(9.7,.3,0),rz=R(-8),bag='red'); new(suitcase,'red','white',loc=(10.3,.15,0),rz=R(10),s=.8)
    grid('water',lambda u,v:(19.0+.5*math.sin(v*5)+(2*u-1)*2.0,-8+16*v,.012),12,60)
    box('grey',(19.0,-.9,.06),(5.4,1.5,.1),.03); road([(16.2,-.9,0),(18,-.9,0),(20,-.9,0),(21.8,-.9,0)],.6,.125)
    for x in(17.8,20.2): [box('white',(x,-.9+s*.78,1.25),(.18,.15,2.5),.04) for s in(-1,1)]; box('white',(x,-.9,2.3),(.15,1.6,.15),.04); [limb('white',(x,-.9+s*.78,2.4),(x+d,-.9+s*.74,.12),.022) for s in(-1,1) for d in(-1.6,-1.05,-.5,.5,1.05,1.6)]
    [new(tree,i,s,loc=(x,y,0),s=.95) for i,(x,y,s) in enumerate([(-3.6,1.6,1.1),(-3.0,2.4,1.4),(1.7,2.4,1),(3.6,1.3,1.2),(2.4,3.3,1.2),(4.6,3.6,1.3),(-3.4,-2.7,.9),(2.6,-2.6,1),(6.2,1.2,1.1),(13.1,1.4,1.2),(14.2,2.6,1.4),(6.8,-2.8,.9),(12.2,-2.7,1),(16.1,2.2,1.1),(22.4,2.0,1.3),(23.2,1.0,1),(21.9,4.6,1.2),(15.8,5.0,1.3),(22.2,-2.8,1)])]
    new(palm,2.1,loc=(14.9,.9,0)); new(palm,1.7,loc=(16.0,-2.6,0)); new(palm,2.0,loc=(21.9,.8,0)); new(house,loc=(23.0,5.6,0),s=1.2)
def a_trip_car(): new(car,'blue',rz=R(4),s=.8)
def tube(m,P,r):
    c=bpy.data.curves.new('t','CURVE'); c.dimensions='3D'; c.bevel_depth=r; c.bevel_resolution=6; sp=c.splines.new('POLY'); sp.points.add(len(P)-1)
    for q,p in zip(sp.points,P): q.co=(*p,1)
    c.materials.append(mat(m)); o=bpy.data.objects.new('t',c); bpy.context.collection.objects.link(o); return [o,sph(m,P[0],r),sph(m,P[-1],r)]
def a_passkey():
    def f():
        blob(.85,.42); box('navy',(0,0,1.25),(1.36,.26,2.4),.2); box('blue',(0,-.115,1.25),(1.18,.07,2.2),.14); box('navy',(0,-.155,2.2),(.34,.03,.07),.03)
        y=-.165; q=lambda r,a: (r*math.cos(R(a)),y,1.45+r*1.12*math.sin(R(a)))
        def ridge(r,a0,a1,l=None,g=None): return tube('white',([(-r*.97,y,l)] if l else [])+[q(r,a0+(a1-a0)*i/48) for i in range(49)]+([(r*.95,y,g)] if g else []),.037)
        ridge(.12,180,0,1.12,1.0); ridge(.25,180,0,1.02,1.16); ridge(.38,180,0,1.2,1.06); ridge(.5,152,28)
        box('yellow',(.62,-.34,.44),(.7,.28,.56),.14); tube('white',[(.4,-.34,.66)]+[(.62+.22*math.cos(R(180-a)),-.34,.82+.24*math.sin(R(180-a))) for a in range(0,181,4)]+[(.84,-.34,.66)],.06)
        sph('navy',(.62,-.485,.49),(.08,.03,.08)); box('navy',(.62,-.485,.37),(.06,.03,.18),.02)
    new(f,rz=R(24))
def a_quiet():
    slab(); road([(2.2,.1,0),(1.0,-.45,0),(-.5,-.55,0),(-2.2,-.9,0)],.33); [new(tree,i,s,loc=(x,y,0),s=.85) for i,(x,y,s) in enumerate([(-1.3,.7,1.1),(-.75,1.2,1.4),(1.35,1.0,1)])]
    cyl('white',(.35,.45,.8),.05,1.6); box('blue',(.35,.4,1.5),(.95,.09,.34),.07,(0,0,R(30))); box('yellow',(.35,.4,1.1),(.8,.09,.28),.07,(0,0,R(42))); new(suitcase,'orange','white',loc=(-.35,.2,0),rz=R(30),s=.62)
def a_home():
    cyl('grass',(0,1.6,-.2),8.6,.4,b=.1,v=160); cyl('leaf',(-5.0,8.2,-.1),3.4,.5,b=.2,v=96); road([(-6.5,-1.1,0),(-3.2,-1.3,0),(-.4,-.9,0),(1.9,.2,0),(3.6,2.3,0),(3.4,5.0,0),(1.2,8.6,0)],.62)
    new(zuma,loc=(-.45,4.3,0),s=1.2); new(car,'blue',loc=(-.55,-.98,.02),rz=R(10),s=.80)
    [new(tree,i,s,loc=(x,y,0),s=.95) for i,(x,y,s) in enumerate([(-3.3,1.4,1.1),(-2.75,2.1,1.4),(1.6,2.3,1),(4.7,1.0,1.2),(-3.6,4.2,1.2),(2.25,3.1,1.2),(-3.75,-2.7,.9),(4.4,3.4,1)])]; new(palm,2.0,loc=(-2.1,.65,0)); new(house,loc=(-3.4,6.4,0),s=1.1); new(house,'white','red',loc=(-2.3,7.0,0),s=1.0); new(palm,1.6,loc=(2.6,-1.7,0))
FRAME=dict(trip=((.10,-1,.36),(9.65,1.2,3.0),27.9,1146,400),trip_car=((.10,-1,.36),(0,0,.85),4.2,4,3),home=((.10,-1,.36),(.35,1.2,3.0),9.3,382,352))
ASSETS={k[2:]:v for k,v in list(globals().items()) if k.startswith('a_')}
sc=bpy.context.scene; sc.render.engine='CYCLES'; sc.cycles.device='CPU'; sc.cycles.samples=SPP; sc.cycles.use_denoising=True; sc.cycles.max_bounces=5
sc.render.film_transparent=True; sc.view_settings.view_transform='Standard'; sc.render.image_settings.file_format='WEBP'; sc.render.image_settings.color_mode='RGBA'; sc.render.image_settings.quality=88
w=bpy.data.worlds.new('w'); sc.world=w; w.use_nodes=True; w.node_tree.nodes['Background'].inputs[0].default_value=lin('#DCE8FF'); w.node_tree.nodes['Background'].inputs[1].default_value=.62
def light(loc,e,size,col):
    l=bpy.data.lights.new('l','AREA'); l.energy=e; l.size=size; l.color=lin(col)[:3]; o=bpy.data.objects.new('l',l); o.location=loc; bpy.context.collection.objects.link(o); o.rotation_euler=(-Vector(loc)).to_track_quat('-Z','Y').to_euler()
def shoot(n):
    reset(); ASSETS[n](); bpy.context.view_layer.update(); side=n.startswith('side'); dg=bpy.context.evaluated_depsgraph_get()
    pts=[o.matrix_world@(Vector(c)*(.62 if o.get('blob') else 1)) for o in bpy.data.objects if o.type=='MESH' and not(o.get('blob') and side) for c in o.evaluated_get(dg).bound_box]
    d=Vector((0.0,-1,.16)) if side else Vector((.72,-1,.74)); d.normalize(); q=d.to_track_quat('Z','Y'); inv=q.to_matrix().transposed(); P=[inv@p for p in pts]
    lo=[min(p[i] for p in P) for i in(0,1)]; hi=[max(p[i] for p in P) for i in(0,1)]; W,H=hi[0]-lo[0],hi[1]-lo[1]; pad=1.05 if side else 1.12; ground=False
    size=max(W,H)*pad; cam=bpy.data.cameras.new('c'); cam.type='ORTHO'; cam.ortho_scale=size; o=bpy.data.objects.new('c',cam); bpy.context.collection.objects.link(o); sc.camera=o
    o.rotation_euler=q.to_euler(); o.location=q@Vector(((lo[0]+hi[0])/2,(lo[1]+hi[1])/2,30)); k=max(W,H)/4
    if n in FRAME:
        dd,cc,sz,fw,fh=FRAME[n]; q=Vector(dd).normalized().to_track_quat('Z','Y'); o.rotation_euler=q.to_euler(); o.location=Vector(cc)+q@Vector((0,0,40)); cam.ortho_scale=sz; k=2.6
    if n=='trip':
        for dr,e,c,an in((Vector((-4,-5,8)),2.6,'#FFF4E2',.35),(Vector((6,-3,4)),.55,'#DCE8FF',.6),(Vector((1,6,6)),.7,'#FFFFFF',.4)):
            l=bpy.data.lights.new('l','SUN'); l.energy=e; l.angle=an; l.color=lin(c)[:3]; q2=bpy.data.objects.new('l',l); bpy.context.collection.objects.link(q2); q2.rotation_euler=(-dr).to_track_quat('-Z','Y').to_euler()
    else: light(Vector((-4,-5,8))*k,900*k*k,5*k,'#FFF4E2'); light(Vector((6,-3,4))*k,220*k*k,6*k,'#DCE8FF'); light(Vector((1,6,6))*k,260*k*k,4*k,'#FFFFFF')
    if ground:
        z=-.65 if n in('abuja','lokoja','lagos','town') else 0
        bpy.ops.mesh.primitive_plane_add(size=60,location=(0,0,z)); bpy.context.object.is_shadow_catcher=True
    a=W/H; sc.render.resolution_x=int(PX*min(1,a*1.0)) if a<1 else PX; sc.render.resolution_y=PX if a<1 else int(PX/a*1.02); 
    if n in FRAME: sc.render.resolution_x=PX; sc.render.resolution_y=int(PX*fh/fw)
    sc.render.filepath=f'{OUT}/{n}.webp'; bpy.ops.render.render(write_still=True); print('DONE',n)
for n in(ONLY or ASSETS): shoot(n)
