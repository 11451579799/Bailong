"""Run from the project root with Blender in background on art/Base.blend."""
from pathlib import Path
import bpy as b
from math import radians
from mathutils import Euler, Vector
root=Path(__file__).resolve().parents[1]
s=b.context.scene
rig=b.data.objects['Jixue.Rig']
bones=rig.pose.bones
eyes=[o.data.shape_keys for o in s.objects if o.type=='MESH' and o.data.shape_keys]
assert Path(b.data.filepath).name=='Base.blend' and not b.data.libraries
s.frame_set(1)
base={j.name:(j.location.copy(),j.rotation_euler.copy()) for j in bones}
# Reuse secondary motion on the costume, hair, tail and wing membranes.
library={}
for f in (1,24,45,55,72,90,108,130,148,167,193):
    s.frame_set(f)
    library[f]={j.name:(j.location.copy(),j.rotation_euler.copy()) for j in bones}

def tracks(owner):
    data=owner.animation_data
    for layer in data.action.layers:
        for strip in layer.strips:
            bag=strip.channelbag(data.action_slot)
            if bag: yield from bag.fcurves
for o in [rig]+eyes:
    for fc in tracks(o):
        for mod in list(fc.modifiers):
            if mod.type=='CYCLES':fc.modifiers.remove(mod)
        if fc.keyframe_points[-1].co.x<193:
            fc.keyframe_points.insert(193,fc.evaluate(1))
    o.animation_data.action.use_cyclic=False
s.frame_end=408
s.frame_preview_end=408
s.use_preview_range=False
# local time, reference pose, head pitch/roll/yaw, chest pitch/roll/yaw,
# gaze x/z, upper lid. A leading glance precedes the movement of the shoulders.
clips=[
('01  察觉 · 回眸',[
(0,1,0,0,0,0,0,0,0,0,0),(4,1,0,0,0,0,0,0,.85,.05,.04),
(12,24,1.5,1.5,6,.4,.3,1,.46,.15,.11),
(23,45,-2,4,10,-.55,1,2,.19,-.25,.19),
(34,55,-1.6,3.6,8,-.3,.8,1.6,-.37,-.24,.16),
(43,45,.8,2,5,.35,.3,1,-.38,0,.08),
(46,45,1.4,1.3,4,.35,.3,.7,0,0,1),(48,45,1.4,1,3,.33,.3,.5,0,0,1),
(52,24,.5,.5,1,.2,.2,.3,-.19,.05,.03),(62,1,-.4,-.4,-1,0,0,0,0,.05,0),
(72,1,0,0,0,0,0,0,0,0,0)]),
('02  近语 · 抬眸',[
(0,1,0,0,0,0,0,0,0,0,0),(5,1,.8,0,-.5,.3,0,0,-.4,-.62,.13),
(11,24,2,-1,-1,1,-.3,0,-.26,-.18,1),(13,24,2,-1,-1,1,-.3,0,0,0,1),
(18,45,1,-3,-2,2.4,-.7,-.5,.2,.44,.25),
(29,55,-2.7,-6.5,-4.2,4.4,-1.1,-1.2,.44,.87,.18),
(39,55,-3.4,-6,-4,4.2,-1.2,-1,.36,.7,.21),
(47,45,-4.8,-3.8,-2,2.5,-.7,-.6,.17,.25,.25),
(57,24,-2.9,1,1,-.5,.6,.3,-.3,-.3,.12),
(65,1,-.6,.7,.5,-.3,.3,0,0,-.08,.02),(72,1,0,0,0,0,0,0,0,0,0)]),
('03  龙威 · 扬翼',[
(0,1,0,0,0,0,0,0,0,0,0),(6,24,2.4,-1,-3,1,-.4,-.6,-.7,0,.13),
(11,45,2.8,-2,-4,1.2,-.6,-1,0,0,1),(13,55,2,-2,-4,.8,-.5,-1,0,0,1),
(21,72,-2.6,1,2,-1,.6,1,.65,.28,.08),
(28,90,-5.4,3,5,-1.6,.9,1.7,-.2,-.33,.14),
(38,108,-4,3.2,4,-1.4,.8,1.3,-.26,-.44,.15),
(51,130,-1.2,1.7,2.6,-.3,.4,.7,-.25,-.2,.08),
(59,148,1,-.8,-1,.75,-.3,-.5,0,0,.11),
(66,167,.2,-.5,-.5,.25,-.1,0,0,0,.02),(72,1,0,0,0,0,0,0,0,0,0)])]
for ci,(label,keys) in enumerate(clips):
    start=193+ci*72
    s.timeline_markers.new(label,frame=start)
    for t,ref,hx,hy,hz,cx,cy,cz,gx,gz,lid in keys:
        f=start+t
        for j in bones:
            loc,rot=library[ref][j.name]
            j.location=loc
            j.rotation_euler=rot
            if j.name in ('Head','Chest'):
                R=j.bone.matrix_local.to_3x3()
                angles=(hx,hy,hz) if j.name=='Head' else (cx,cy,cz)
                j.rotation_euler=(R.transposed()@Euler(tuple(map(radians,angles))).to_matrix()@R).to_euler()
            if ci==2 and j.name.startswith('Wing'):
                neutral=base[j.name][1]
                j.rotation_euler=[a+(v-a)*1.19 for v,a in zip(rot,neutral)]
            if j.name.startswith('Tail.'):
                num=int(j.name[-1])
                weight=[.95,1.14,1.36][ci]
                j.rotation_euler=[a+(v-a)*weight for v,a in zip(rot,base[j.name][1])]
            for path in ('location','rotation_euler'):
                j.keyframe_insert(path,frame=f,group=j.name)
        for mesh in eyes:
            for k,val in zip(('Blink','Look.Left','Look.Right','Look.Up','Look.Down'),(lid,-gx,gx,gz,-gz)):
                if k in mesh.key_blocks:
                    key=mesh.key_blocks[k]
                    key.value=max(0,val)
                    key.keyframe_insert('value',frame=f)
for o in [rig]+eyes:
    for fc in tracks(o):
        for p in fc.keyframe_points:
            if p.co.x>=193:
                p.interpolation='BEZIER'
                p.handle_left_type=p.handle_right_type='AUTO_CLAMPED'
        fc.update()
s.name='霁雪  |  互动动作'
s.frame_set(222)
b.context.preferences.filepaths.save_version=0
b.ops.wm.save_as_mainfile(filepath=str(root/'art/Jixue.blend'),compress=True,relative_remap=False)
