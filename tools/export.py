from pathlib import Path
import bpy
import numpy as np
import struct
root=Path(__file__).resolve().parents[1]
scene=bpy.context.scene
objects=[o for o in scene.objects if o.type=='MESH' and not o.hide_render]
faces=(root/'art/topology.bin').read_bytes()
indices=np.frombuffer(faces,dtype='>u2').reshape(-1,11)[:,2::3]
parts=[]
def topology(o,m,offset):
    parts.extend(tuple(offset+i for i in tri.vertices) for tri in m.loop_triangles)
def sample(frame):
    scene.frame_set(frame)
    graph = bpy.context.evaluated_depsgraph_get()
    parts = []
    offset = 0
    for src in objects:
        o = src.evaluated_get(graph)
        m = o.data
        count = len(m.vertices)
        if frame == 1:
            counts[src.name] = count
            assert o.matrix_world.determinant()>0
            topology(o,m,offset)
        assert counts[src.name] == count, (frame,src.name)
        points = np.empty(3*count,np.float32)
        m.vertices.foreach_get('co',points)
        transform = np.array(o.matrix_world)
        xyz = points.reshape((-1,3)) @ transform[:3,:3].T + transform[:3,3]
        # Blender looks down +Y. A zero-yaw Minecraft entity faces +Z.
        parts.append(xyz[:,[0,2,1]] * [1,1,-1])
        offset += count
    return np.concatenate(parts)

counts = {}

frames=np.stack([sample(f) for f in range(1,410)])
assert np.array_equal(indices,parts), 'Mesh order changed. Rebuild the atlas before exporting.'
for i in (192,264,336,408):
    err=np.abs(frames[0]-frames[i]).max()
    print('seam',i,err)
    assert err<.001
print('floor',frames[:,:,1].min(),'bounds',frames.min((0,1)),frames.max((0,1)))
motion=np.rint(frames[:-1]*2600)
delta=np.diff(motion,axis=0,prepend=np.zeros_like(motion[:1]))
assert np.abs(motion).max()<32768 and np.abs(delta).max()<32768
print('max step',np.abs(delta[1:]).max()/2600)
with (root/'art/motion.bin').open('wb') as fp:
    fp.write(struct.pack('>4sIII',b'JMI1',motion.shape[1],len(faces)//22,len(motion)))
    fp.write(faces)
    fp.write(delta.transpose(0,2,1).astype('>i2').tobytes())
