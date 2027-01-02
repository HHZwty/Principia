"""Rebuild original pixel textures, models, and language files (Python 3 + Pillow)."""
from pathlib import Path
from PIL import Image, ImageDraw
import json, random

root = Path(__file__).resolve().parents[1] / 'foundation/src/main/resources/assets/principia'

def save(file, data):
    path = root / file
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=None if "elements" in data else 2) + '\n', encoding='utf-8', newline='\n')

def png(file, im):
    path = root / ('textures/' + file + '.png')
    path.parent.mkdir(parents=True, exist_ok=True)
    im.save(path)

random.seed(7)
colors = {'iron':'71818b', 'steel':'a7b9bf', 'slate':'394956', 'dark':'26313e', 'brass':'d79540',
          'copper':'aa5932','teal':'317a79', 'stripe':'d99942', 'signal':'71ece3', 'dim':'ea7036', 'boost':'e6f48c'}
for name, value in colors.items():
    im = Image.new('RGB',(16,16))
    rgb = bytes.fromhex(value)
    for y in range(16):
        for x in range(16):
            # Matching outer edges let shafts tile; inset highlights retain the bevel.
            edge = min(x, y, 15-x, 15-y)
            bevel = -16 if edge == 0 else 16 if edge == 1 and (x==1 or y==1) else 0
            b = random.randrange(-4,5) + bevel
            if name=='steel': b += (3,12,-7,-5,2,0,-8,0)[x%8]
            if name=='stripe' and (2*(x+y))%15 < 7: b -= 115
            im.putpixel((x,y),tuple(max(0,min(v+b,255)) for v in rgb))
    png('block/'+name, im)

# Model local Y is the rotation axis. Tiny axial offsets keep coplanar end faces apart.
models={}
def box(a,b,t,angle=0):
    e={'from':a, 'to':b, 'faces':{side:{'texture':'#'+t, 'uv':[0,0,16,16]} for side in ('north','south','up','down','east','west')}}
    if angle: e['rotation']={'axis':'y','angle':angle,'origin':[8,8,8]}
    elements.append(e)

def cylinder(r, lo, hi, t):
    half=round(r*.412,3)
    for i,angle in enumerate((0,45)):
        for a,b in ((r,half),(half,r)):
            d=len(elements)*.001
            box([8-a,round(lo-d,3),8-b],[8+a,round(hi+d,3),8+b],t,angle)

def axle():
    box([6,0,6],[10,16,10],'iron')
    for y in (1,13): box([5.5,y,5.5],[10.5,y+2,10.5],'brass')

def finish(name):
    models[name]=elements.copy()
    used={e['faces']['up']['texture'][1:] for e in elements}
    textures={k:'principia:block/'+k for k in sorted(used)}
    textures['particle']='principia:block/iron'
    save('models/block/'+name+'.json',{'parent':'minecraft:block/block','textures':textures,'elements':elements})
    elements.clear()

elements=[]
axle(); box([7,.2,5.9],[8,15.8,6.1],'signal'); finish('shaft')
for name,r in [('gear_20',4),('gear_40',7.85),('gear_60',11.65),('fine_gear_30',5.25),('fine_gear_60',10.5),('flywheel',7.25)]:
    axle()
    rim = 'teal' if name=='flywheel' or name.startswith('fine_') else 'brass'
    cylinder(r-.95,5.5,10.5,rim)
    cylinder((r-.95)*.80,5.2,10.8,'slate')
    for angle in (0,45):
        box([7,5,8-r+1],[9,11,8+r-1],'iron',angle)
        box([8-r+1,5,7],[8+r-1,11,9],'iron',angle)
    if name!='flywheel':
        for angle in ((0,45) if name in ('gear_20','fine_gear_30') else (0,22.5,45,-22.5)):
            for x,z in [(0,1),(1,0),(0,-1),(-1,0)]:
                cx,cz=8+x*(r-.82),8+z*(r-.82)
                box([cx-.82,5.4,cz-.82],[cx+.82,10.6,cz+.82],rim,angle)
    box([5,4.5,5],[11,11.5,11],'copper')
    box([7.25,4.8,8+r-2.35],[8.75,11.2,8+r-.9],'signal')
    finish(name)
# 16-sided roll with a narrow bronze index strip that makes speed visible from the side.
for i,angle in enumerate((0,22.5,45,-22.5)):
    for a,b in ((7.77,1.55),(1.55,7.77)):
        d=len(elements)*.004
        box([8-a,.31+d,8-b],[8+a,15.69-d,8+b],'steel',angle)
box([7,.44,.15],[9,15.56,.26],'brass')
for y in (.1,15.72): box([3,y,3],[13,y+.18,13],'slate')
finish('roll')
# An indexed knurled sleeve, within the same nominal outer diameter.
axle()
cylinder(7,.28,15.72,'slate')
for angle in (0,22.5,45,-22.5):
    for a,b in ((7.75,.62),(.62,7.75)):
        box([8-a,.5,8-b],[8+a,15.5,8+b],'steel',angle)
for y in (.18,15.5): cylinder(6,y,y+.3,'brass')
finish('toothed_roll')
# Metering drum and counterknife. One full-width edge on the upper shaft.
axle(); cylinder(7.03,1.3,14.7,'slate')
for y in (1,12.8): cylinder(7.14,y,y+2.2,'teal')
for angle in (0,45):
    box([7.55,1.2,.65],[8.45,14.8,1.05],'brass',angle)
    box([7.55,1.2,14.95],[8.45,14.8,15.35],'iron',angle)
finish('shear_feed')
axle(); cylinder(3.75,1.5,14.5,'iron')
for y in (1.1,13.4): cylinder(5.1,y,y+1.5,'copper')
box([10,1.4,6.3],[14.6,14.6,9.7],'stripe')
box([14.6,1.7,7.4],[15.94,14.3,8.6],'steel')
box([2.4,2,5.3],[5,14,10.7],'dark')
finish('knife_rotor')
for y in (0,13): box([0,y,0],[16,y+3,16],'slate')
for x in (1,12):
    for z in (1,12): box([x,3,z],[x+3,13,z+3],'iron')
box([0,3,7],[16,13,9],'teal'); box([7,3,0],[9,13,16],'teal'); finish('frame')
box([.5,2,.5],[15.5,14,15.5],'slate'); box([1.5,1,1.5],[14.5,15,14.5],'teal')
box([0,5,0],[16,11,16],'iron'); cylinder(5,.5,15.5,'brass'); box([5,0,5],[11,16,11],'dark'); finish('bearing')
# Conveyor local X is the axle. The tread stays horizontal, end drums spin in the BER.
box([1,7,0],[15,14.8,16],'dark')
for x in (0,14):
    box([x,2,0],[x+2,6,16],'teal')
    for z in (1,12): box([x,6,z],[x+2,12,z+3],'brass')
for z in range(0,16,4): box([1.05,14.8,z+.2],[14.95,15.3,z+3.8],'slate')
for x in (1,14): box([x,15.3,0],[x+1,15.55,16],'stripe')
finish('belt')
# An independently driven pair of feed rolls under a guarded guillotine.
box([.5,.4,0],[15.5,3,16],'slate')
for x in (0,13):
    box([x,3,5],[x+3,15,11],'teal')
    box([x+.25,4,0],[x+2.75,6,16],'iron')
    for z in (1,12): box([x+.15,3,z],[x+2.85,7,z+3],'brass')
box([.2,13,.5+4],[15.8,15.8,11.5],'slate')
box([3.1,9,7.25],[12.9,13,8.75],'steel')
for z in (5,10): box([2.9,10.5,z],[13.1,13,z+1],'stripe')
box([3,6.3,0],[13,7,16],'iron')
box([3.1,7,7],[12.9,7.5,9],'dark')
finish('mechanical_shear')
for i, lamp in enumerate(('signal','dim','boost')):
    box([1,1,1],[15,15,15],'teal')
    for y in (1,12): box([0,y,0],[16,y+3,16],'slate')
    for y in (4,10.5): box([.5,y,.5],[15.5,y+1.5,15.5],'copper')
    for y in (6,7.5,9): box([.25,y,.25],[15.75,y+.5,15.75],'iron')
    box([3,5.5,0],[13,10.5,16],'dark'); box([0,5.5,3],[16,10.5,13],'dark')
    box([5,7,-.05],[11,9,16.05],lamp); box([-.05,7,5],[16.05,9,11],lamp)
    cylinder(5,.15,15.85,'stripe'); box([5,0,5],[11,16,11],'iron'); finish(['motor','motor_low','motor_boost'][i])

# Calibrated brake with exposed brass end rings and a three-state indicator band.
for suffix,lamp in zip(('', '_low','_boost'),('signal','brass','boost')):
    axle()
    for y in (1,12): cylinder(6,y,y+3,'brass')
    box([1,4,1],[15,12,15],'slate')
    for y in (4.5,10.5): box([.6,y,.6],[15.4,y+1,15.4],'iron')
    for i in range(1+('','_low','_boost').index(suffix)):
        x=4+i*3
        box([x,6.4,.8],[x+2,9.6,15.2],lamp)
        box([.8,6.4,x],[15.2,9.6,x+2],lamp)
    finish('load_bench'+suffix)

# Grooved pulleys. Flanges leave the centre free for two open belt runs.
for name,radius in [('small_pulley',2),('pulley',4),('large_pulley',6)]:
    box([6.6,0,6.6],[9.4,16,9.4],'iron')
    cylinder(radius-.12,5,11,'dark')
    for y in (4,10.9):
        cylinder(radius+.55,y,y+1.1,'teal')
        cylinder(radius*.66,y-.12,y+1.22,'slate')
        box([7.45,y-.2,8-radius-.35],[8.55,y+1.3,7.65],'signal')
    cylinder(1.7,3.2,12.8,'brass')
    finish(name)
# Only the end pulley renders the actual belt; keep a particle model for breaking it.
for y in (3,12): box([5,y,0],[11,y+1,16],'dark')
finish('drive_belt')
im=Image.new('RGB',(16,16),'#222934'); d=ImageDraw.Draw(im)
for x in (0,1,14,15): d.line((x,0,x,15),'#74452c' if x in (0,15) else '#dc9041')
for y in (2,6,10,14): d.line((2,y,13,y),'#344351')
d.rectangle((2,7,13,8),'#a77244'); d.line((5,7,10,7),'#f1c570')
png('block/drive_strap',im)

# Local +Y: cyan output. Yellow collar: input.
box([6,0,6],[10,16,10],'steel')
box([1,3,1],[15,13,15],'slate')
for lo,hi,metal in [(1,3,'brass'),(13,15,'signal')]:
    cylinder(4.4,lo,hi,metal)
    a=3.2 if lo==1 else 11.8
    box([.7,a,.7],[15.3,a+1,15.3],metal)
for x in (1.4,12.6):
    for z in (1.4,12.6): box([x,2.7,z],[x+2,13.3,z+2],'iron')
for k in range(4):
    a=5+k*1.55
    for reverse in (False,True):
        start=14.9 if reverse else .45
        box([4+k*.7,a,start],[12-k*.7,a+.8,start+.65],'steel')
        box([start,a,4+k*.7],[start+.65,a+.8,12-k*.7],'steel')
finish('cvt')

# 光学方块：模型正面朝北，blockstate 以 multipart 按 facing 旋转。
box([2,2,2],[14,14,14],'slate'); box([3,3,3],[13,13,13],'teal')
for x in (4,12):
    for y in (4,12): box([x,y,2],[x+1.5,y+1.5,14],'brass')
box([5,5,0],[11,11,2],'signal'); finish('optical_source')
box([2,2,2],[14,14,14],'slate'); box([3,3,3],[13,13,13],'dark')
box([4,4,7],[12,12,9],'steel',45); box([5,5,5],[11,11,11],'brass'); finish('optical_mirror')
box([2,2,2],[14,14,14],'teal'); box([3,3,3],[13,13,13],'dark')
box([4,4,7],[12,12,9],'steel',45); box([4,4,4],[12,12,6],'signal'); finish('optical_splitter')
box([2,2,2],[14,14,14],'slate'); box([3,3,3],[13,13,13],'dark')
box([4,4,0],[12,12,2],'boost'); box([5,5,2],[11,11,4],'signal'); finish('optical_filter')
box([2,2,2],[14,14,14],'slate'); cylinder(5.4,3,13,'dark'); cylinder(4.2,3.5,12.5,'signal')
box([4,4,0],[12,12,2.5],'teal'); finish('optical_lens')
box([2,2,2],[14,14,14],'dark'); box([3,3,3],[13,13,13],'teal')
box([5,5,0],[11,11,2],'signal'); box([4,11,2],[12,12,6],'brass'); finish('optical_sensor')
box([1,1,1],[15,15,15],'dark')
for y in (3,7,11): box([2,y,2],[14,y+1,14],'iron')
box([1,7,1],[15,9,15],'steel'); finish('optical_absorber')
box([2,2,2],[14,14,14],'teal'); box([3,3,3],[13,13,13],'dark')
box([5,5,0],[11,11,1.5],'signal'); box([5,11,0],[11,13,3],'brass')
box([4,4,5],[12,12,11],'iron'); finish('optical_processor')

names={'toothed_roll':('齿面轧辊','Toothed Roll'),'load_bench':('机械负载台','Mechanical Load Bench'),'tachometer':('转速表','Tachometer'),'torque_meter':('扭矩表','Torque Meter'),
 'power_meter':('功率计','Power Meter'),'cvt':('无级变速箱','Continuously Variable Transmission'),
 'cvt_plan':('无级变速试车台搭建图','CVT Test Bench Plan'),
 'mill_plan':('试验轧机搭建图','Rolling Mill Plan'),'wrench':('观察扳手','Inspection Wrench'),
 'engineer_goggles':('工程师护目镜',"Engineer's Goggles"),
 'identification_module':('基础识别模块','Identification Module'),
 'kinematics_module':('运动学模块','Kinematics Module'),
 'dynamics_module':('动力学模块','Dynamics Module'),
 'structure_module':('结构分析模块','Structure Analysis Module'),
 'optical_module':('光学显示拓展模块','Optical Display Module'),
 'rolled_steel':('旧版非标钢板','Legacy Rolled Steel'),
 'hand_shear':('手动剪板器','Hand Plate Shear'),
 'cut_steel_plate_10mm':('标准钢板 · 10 mm','Standard Steel Plate · 10 mm'),
 'cut_steel_plate_20mm':('标准钢板 · 20 mm','Standard Steel Plate · 20 mm'),
 'long_steel_plate':('长钢板','Long Steel Plate'), 'workpiece':('中间产物','Industrial Workpiece'),
 'hot_billet':('热钢坯 · 25 mm','Hot Steel Billet · 25 mm'),'steel_plate_20mm':('长厚钢板 · 20 mm','Long Steel Plate · 20 mm'),
 'steel_plate_10mm':('长钢板 · 10 mm','Long Steel Plate · 10 mm'),'motor':('创造动力源','Creative Motor'),
 'small_pulley':('小带轮 · Ø250 mm','Small Pulley · Ø250 mm'),
 'pulley':('标准带轮 · Ø500 mm','Standard Pulley · Ø500 mm'),
 'large_pulley':('大带轮 · Ø750 mm','Large Pulley · Ø750 mm'),
 'drive_belt':('动力皮带段','Drive Belt Span'),
 'transmission_belt':('传动皮带','Transmission Belt'),
 'tandem_plan':('三机架轧制搭建图','Three-Stand Rolling Line Plan'),
 'rotary_shear_plan':('标准旋剪搭建图','Rotary Shear Plan'),
 'shear_feed':('旋剪送料辊','Shear Feed Roll'),'knife_rotor':('旋剪刀轴','Knife Rotor'),
 'fine_gear_30':('30 齿细齿轮','30-Tooth Fine Gear'),'fine_gear_60':('60 齿细齿轮','60-Tooth Fine Gear'),
 'mechanical_shear':('机械剪板机','Mechanical Plate Shear'),
 'belt':('机械输送带','Mechanical Conveyor'),
 'frame':('支撑机架','Support Frame'),'bearing':('轴承','Bearing'),'shaft':('传动轴','Shaft'),
 'flywheel':('飞轮','Flywheel'),'roll':('光面轧辊','Smooth Roll'),
 'optical_source':('光学光源','Optical Source'),'optical_mirror':('反射镜','Mirror'),
 'optical_splitter':('分光器','Beam Splitter'),'optical_filter':('滤光片','Optical Filter'),
 'optical_lens':('透镜','Lens'),'optical_sensor':('光学传感器','Optical Sensor'),
 'optical_absorber':('光吸收体','Optical Absorber'),'optical_processor':('光学工艺头','Optical Process Head'),
 'optical_breakpoint':('光路断点器','Optical Breakpoint Tool')}
for n in (20,40,60): names['gear_'+str(n)]=(f'{n} 齿齿轮',f'{n}-Tooth Gear')
for name in names:
    if name in models:
        if name.startswith('optical_'):
            facing_rot={'north':{},'east':{'y':90},'south':{'y':180},'west':{'y':270},
                        'up':{'x':270},'down':{'x':90}}
            parts=[{'when':{'facing':face},'apply':{'model':'principia:block/'+name,**rot}}
                   for face,rot in facing_rot.items()]
            save('blockstates/'+name+'.json',{'multipart':parts})
            save('models/item/'+name+'.json',{'parent':'principia:block/'+name,'display':{'gui':{'rotation':[40,35,0],'translation':[0,0,0],'scale':[.66]*3}}})
            continue
        variants={}
        for axis,transform in [('x',{'x':90,'y':90}),('y',{}),('z',{'x':90})]:
            if name in ('belt','mechanical_shear'): transform={'y':90} if axis=='z' else {}
            for i,suffix in enumerate(('','_low','_boost') if name in ('motor','load_bench') else ('',)):
                key='axis='+axis+(f',power_setting={i}' if name in ('motor','load_bench') else '')
                if name=='cvt':
                    # Minecraft applies negative X, then negative Y rotations.
                    for positive,x in [('true',{'x':90,'y':0,'z':270}),('false',{'x':270,'y':180,'z':90})]:
                        variants[key+',positive='+positive]={'model':'principia:block/cvt','x':x[axis],'y':90 if axis=='x' else 0}
                    continue
                variants[key]={'model':'principia:block/'+name+suffix,**transform}
        save('blockstates/'+name+'.json',{'variants':variants})
        if name=='drive_belt': continue
        save('models/item/'+name+'.json',{'parent':'principia:block/'+name,'display':{'gui':{'rotation':[40,35,0],'translation':[0,0,0],'scale':[.56]*3 if name in ('gear_60','fine_gear_60') else [.66]*3}}})
    else:
        model={'parent':'minecraft:item/'+('handheld' if name=='wrench' else 'generated'),'textures':{'layer0':'principia:item/'+name}}
        if name=='engineer_goggles':
            model['display']={'head':{'translation':[0,-.75,-7.6],'scale':[.93,.8,1]}}
        save('models/item/'+name+'.json',model)
for i,lang in enumerate(('zh_cn','en_us')):
    labels={('block' if key in models else 'item')+'.principia.'+key:pair[i] for key,pair in names.items()}
    labels['tab.principia.workshop']=('工业原理 · 机械试验','PRINCIPIA · Workshop')[i]
    save('lang/'+lang+'.json',labels)

ink='#192738'
def icon():
    im=Image.new('RGBA',(16,16),ink+'00'); return im,ImageDraw.Draw(im)
im,d=icon(); d.rectangle((1,2,14,13),'#215886',ink); d.rectangle((2,3,13,12),'#357e99','#58bbc5')
for x in (4,11): d.line((x,5,x,10),'#eff5db')
for y in (5,9): d.rectangle((5,y,10,y+1),'#b2ecea')
d.rectangle((0,1,2,14),'#d59a56',ink); d.rectangle((13,1,15,14),'#f2c67b',ink); d.line((3,8,12,8),'#ffce65'); png('item/mill_plan',im)
d.rectangle((3,3,12,12),'#185554');d.ellipse((5,4,10,9),'#da733e',ink)
d.line((7,6,10,9),'#fff6da',2);d.line((4,11,11,11),'#75e6cf',2)
png('item/rotary_shear_plan',im)
d.rectangle((3,3,12,12),'#124660');d.line((3,8,12,8),'#f2ab47')
for x in (3,7,11):
    for y in (4,9): d.rectangle((x,y,x+1,y+2),'#94fff5')
png('item/tandem_plan',im)
d.rectangle((3,3,12,12),'#124660');d.line((4,6,10,4,12,6,12,10,10,11,4,9,4,6),'#b3cee0')
d.ellipse((3,6,6,9),'#ffbf53'); d.ellipse((8,5,12,10),'#73fff3');d.point((10,7),ink)
png('item/cvt_plan',im)
im,d=icon(); d.rounded_rectangle((0,3,15,13),5,'#303b48',ink)
d.rounded_rectangle((1,4,14,12),4,outline='#db8c45')
d.rounded_rectangle((3,6,12,10),2,ink+'00',ink)
d.rectangle((6,3,8,5),'#edb85c',ink);d.line((3,12,10,12),'#906341')
png('item/transmission_belt',im)
im,d=icon(); d.line((2,13,11,4),ink,5); d.line((2,13,11,4),'#e6ac59',3); d.line((3,13,11,5),'#8a5031'); d.ellipse((0,10,5,15),'#ba743a',ink);d.rectangle((2,12,3,13),ink)
d.polygon([(7,6),(7,3),(10,0),(12,0),(10,3),(12,5),(15,2),(15,6),(12,8),(9,8)],'#baced2',ink);d.line((8,5,10,7),'#627789',2);d.point((8,7),'#73ffff');png('item/wrench',im)
for name,h,top,side,edge in [('rolled_steel',2,'#76c7c4','#366776','#d6fffb'),('hot_billet',4,'#fa9939','#bc472b','#ffe37a'),('cut_steel_plate_20mm',2,'#acbfce','#567286','#e1f3f7'),('cut_steel_plate_10mm',1,'#95b6bd','#486379','#d3fafa')]:
    im,d=icon(); y=8-h//2
    d.polygon([(0,y),(9,y-5),(15,y-2),(15,y+h-1),(6,y+4+h),(0,y+h+1)],side,ink)
    d.polygon([(0,y),(9,y-5),(15,y-2),(6,y+3)],top,ink);d.line((2,y,6,y+2),edge);d.line((6,y+2,13,y-2),edge)
    d.line((5,y-1,9,y-3),edge);d.point((7,y),edge)
    if h==4:
        for x in (2,5,12): d.line((x,2,x+1,1),'#ffc155')
    png('item/'+name,im)

# A narrow strip with a bright rolled edge, a tagged offcut and lever shears.
for name,h in [('steel_plate_10mm',1),('steel_plate_20mm',2),('long_steel_plate',1)]:
    im,d=icon()
    d.polygon([(0,10),(11,2),(15,4),(15,5+h),(4,13+h),(0,11+h)],'#405a70',ink)
    d.polygon([(0,10),(11,2),(15,4),(4,12)],'#a7c4ce' if h==1 else '#859cac',ink)
    d.line((4,11,13,4),'#cef5ee'); d.line((3,9,10,4),'#e1faf5')
    d.line((1,11,3,12),'#5ad5cf' if h==1 else '#ffc471'); png('item/'+name,im)
im,d=icon(); d.polygon([(1,7),(8,3),(14,6),(14,9),(7,13),(1,10)],'#426470',ink)
d.polygon([(1,7),(8,3),(14,6),(7,10)],'#7db5b4',ink); d.line((3,7,7,9),'#def3e5')
d.rectangle((9,8,14,13),'#f9c274',ink); d.line((11,10,13,10),ink); d.point((11,11),ink); png('item/workpiece',im)
im,d=icon(); d.rectangle((1,11,14,14),'#476977',ink);d.line((2,12,13,12),'#bde1e1')
d.polygon([(1,8),(10,4),(12,6),(4,11),(1,11)],'#c3d8db',ink); d.line((5,9,10,6),'#7395a4')
d.line((8,6,14,1),ink,4); d.line((8,6,14,1),'#e9a74d',2);d.ellipse((0,7,5,12),'#237d77',ink);d.rectangle((2,9,3,10),'#f6d083');png('item/hand_shear',im)

# Brass rims, split bridge and two blue-green lenses. Same drawing on the helmet and in inventory.
im,d=icon(); d.rectangle((0,5,15,9),'#834b36',ink); d.rectangle((6,6,9,8),'#ffd381',ink)
for x in (1,9):
    d.rounded_rectangle((x,4,x+5,11),radius=2,fill='#aa6439',outline=ink)
    d.rectangle((x+1,5,x+4,9),'#28748a'); d.line((x+1,5,x+4,5),'#ffe3a2')
    d.line((x+1,6,x+1,8),'#63ece3'); d.line((x+2,6,x+3,6),'#d8ffff')
    d.point((x+3,8),'#59bbb8'); d.line((x+2,10,x+3,10),'#ffb765')
png('item/engineer_goggles',im)
for name,color in [('identification','#93dfff'),('kinematics','#60e4c6'),('dynamics','#ffc373'),('structure','#c7adff'),('optical','#8de6ff')]:
    im,d=icon()
    for x in range(3,14,3): d.rectangle((x,1,x+1,14),'#e4ad66')
    d.rounded_rectangle((1,2,14,13),radius=2,fill='#466274',outline=ink)
    d.rectangle((3,3,12,12),'#182e3a',color); d.point((2,4),'#d4f6fe')
    if name=='identification':
        d.ellipse((5,5,9,9),outline=color); d.line((9,9,11,11),color,2)
    elif name=='kinematics':
        d.arc((5,5,10,10),5,290,color); d.polygon([(8,7),(10,4),(10,7)],color)
    elif name=='dynamics':
        d.polygon([(8,4),(5,8),(8,8),(6,11),(11,7),(8,7),(10,4)],color)
    elif name=='structure':
        d.line((5,10,5,6,10,6,10,10),color); d.line((5,10,10,6),color); d.line((4,10,11,10),color)
    else:
        d.ellipse((4,5,9,10),outline=color); d.line((9,7,13,7),color,2)
        d.line((10,4,13,4),color); d.line((10,10,13,10),color); d.point((5,7),color)
    png('item/'+name+'_module',im)

# 光路断点器：一条光路加两个铜色断点标记。
im,d=icon(); d.line((2,13,11,4),'#73e3dd',3); d.line((2,13,11,4),'#d7ffff',1)
d.rectangle((4,8,7,11),'#d79540',ink); d.rectangle((8,4,11,7),'#d79540',ink)
d.line((5,9,6,10),'#ffe3a2'); d.line((9,5,10,6),'#ffe3a2'); png('item/optical_breakpoint',im)
