"""Render a pair of clean, muted SBS projection test movies. No existing imagery is used.

Requires Python 3.10+, moderngl, an OpenGL 3.3 driver, and FFmpeg with libx264.
    python tools/panorama_demo.py output [--preview]
Each output pixel traces a separate ray from the tangent stereo baseline.
The 180° version is the forward hemisphere of the very same stereo render.
"""
import argparse
from pathlib import Path
from subprocess import Popen, PIPE
import moderngl as gl

parser = argparse.ArgumentParser()
parser.add_argument("output", type=Path)
parser.add_argument("--preview", action="store_true")
args = parser.parse_args()
target = args.output.resolve()
target.mkdir(exist_ok=True, parents=True)
context = gl.create_standalone_context(require=330)
print("Renderer:", context.info["GL_RENDERER"], flush=True)
width, height, fps, seconds = 3840, 960, 24, 16
surface = context.simple_framebuffer((width, height), components=3)
surface.use()
program = context.program(vertex_shader="""#version 330
void main(){
    vec2 pos=vec2((gl_VertexID<<1)&2,gl_VertexID&2);
    gl_Position=vec4(2.*pos-1.,0.,1.);
}
""",fragment_shader=Path(__file__).with_name("observatory.frag").read_text(encoding="utf-8"))
quad = context.vertex_array(program, [])
common = ["ffmpeg","-v","error","-y","-f","rawvideo","-s",f"{width}x{height}",
          "-pix_fmt","rgb24","-framerate",str(fps),"-i","pipe:0"]
if args.preview:
    output = ["-frames:v","1",str(target/"spherical-view.png")]
else:
    # Crop the center half of each eye for the front-only 180° version.
    filters = ("[0:v]split=3[all][l][r];[l]crop=960:960:480:0[left];"
               "[r]crop=960:960:2400:0[right];[left][right]hstack[front]")
    opts = ["-an","-c:v","libx264","-threads","5","-preset","fast","-crf","16","-pix_fmt","yuv420p",
            "-g","48","-movflags","+faststart"]
    output = ["-filter_complex",filters,"-map","[all]",*opts,str(target/"Observatory_VR360_SBS.mp4"),
              "-map","[front]",*opts,str(target/"Observatory_VR180_SBS.mp4")]
process = Popen(common+output, stdin=PIPE)
try:
    total = 1 if args.preview else fps*seconds
    for i in range(total):
        program["phase"].value = i/(fps*seconds)*6.28318530718
        quad.render(gl.TRIANGLES, vertices=3)
        process.stdin.write(surface.read(components=3,alignment=1))
        if i%48==0:
            print(i, "/", total, flush=True)
finally:
    process.stdin.close()
    status = process.wait()
    if status:
        raise SystemExit(status)
