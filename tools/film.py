"""Build the linear RGB film bridge against the pinned Android Spektrafilm engine."""
from pathlib import Path
import os, subprocess as sp, shutil, re, sys
base=Path(__file__).resolve().parents[1]
cache=base/'.inputs'
src=cache/'spektra'
if not src.exists():
    sp.check_call(['git','clone','https://github.com/thetechgeekko/Spektrafilm-android.git',str(src)])
    sp.check_call(['git','-C',str(src),'checkout','e70771cf99e61481feb471d5c4ac827a488c73f6'])
assert sp.check_output(['git','-C',str(src),'rev-parse','HEAD']).decode().strip()=='e70771cf99e61481feb471d5c4ac827a488c73f6'
root=src/'engine/spektra-core/src/main/cpp'
target=cache/'film-source'
if not target.exists():
    shutil.copytree(root,target)
file=target/'spektra.cpp'
s,n=re.subn(r'fast_sampler = \(p->gpu_export != 0 && p->allow_gpu_scan != 0\);','fast_sampler = false;',(root/'spektra.cpp').read_text(encoding='utf8'))
assert n==4
# Report actual render bands on the calling thread. Optional pre-passes can be skipped.
s='extern "C" void mira_band_progress(float);\n'+s
for count,portions in [('plan.bands',[(.22,.04),(.26,.04),(.30,.24)]),('pass_bands',[(.54,.12),(.66,.26)])]:
    needle='for (int i = 0; i < '+count+'; ++i) {'
    blocks=s.split(needle)
    assert len(blocks)==1+len(portions)
    s=blocks[0]+''.join(needle+f'\n mira_band_progress({a}f+{b}f*i/{count});'+part for part,(a,b) in zip(blocks[1:],portions))
if not file.exists() or file.read_text(encoding='utf8')!=s:
    file.write_text(s,encoding='utf8')
libs=base/'app/src/main/jniLibs/arm64-v8a'
native=base/'app/src/main/film'
cmake=(root/'CMakeLists.txt').read_text(encoding='utf8').replace('spektra_jni.cpp','"'+(native/'develop.cpp').as_posix()+'"')
cmake+='\ntarget_link_libraries(spektra "'+(libs/'libonnxruntime.so').as_posix()+'")\ntarget_link_options(spektra PRIVATE -Wl,-z,max-page-size=16384 -s)\n'
cmake+='\ntarget_include_directories(spektra PRIVATE "'+(cache/'unicorn/include').as_posix()+'")\ntarget_link_libraries(spektra "'+(libs/'libunicorn.so').as_posix()+'")\n'
(target/'CMakeLists.txt').write_text(cmake,encoding='utf8')
out=cache/'film-build'
sp.check_call(['cmake','-S',str(target),'-B',str(out),'-G','Ninja','-DCMAKE_TOOLCHAIN_FILE='+os.environ['ANDROID_NDK_HOME']+'/build/cmake/android.toolchain.cmake','-DANDROID_ABI=arm64-v8a','-DANDROID_PLATFORM=android-29','-DCMAKE_BUILD_TYPE=Release','-DSPK_ENABLE_VULKAN=ON','-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON'])
sp.check_call(['cmake','--build',str(out),'--parallel','8'])
shutil.copyfile(out/'libspektra.so',libs/'libspektra.so')
