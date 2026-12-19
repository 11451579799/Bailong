import bpy as b
from pathlib import Path
s=b.context.scene
p=b.context.preferences.addons['cycles'].preferences
p.compute_device_type='OPTIX'
for d in p.get_devices_for_type('OPTIX'): d.use=d.type=='OPTIX'
s.cycles.device='GPU'
s.cycles.denoiser='OPTIX'
s.cycles.samples=6
s.cycles.max_bounces=4
s.cycles.use_denoising=True
s.render.use_persistent_data=True
s.render.resolution_percentage=100
s.render.resolution_x=640
s.render.resolution_y=800
s.render.image_settings.file_format='PNG'
s.camera.data.ortho_scale=12.8
s.camera.location.z=5.8
folder=Path(__file__).resolve().parents[1]/'build/frames'
folder.mkdir(exist_ok=True)
for f in dict.fromkeys([216,295,365]+list(range(193,409))):
    s.frame_set(f)
    s.render.filepath=str(folder/('%03d.png'%f))
    b.ops.render.render(write_still=True)
