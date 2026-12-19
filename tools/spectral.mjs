// Prepare the two fixed JTL response tables. No source photograph is used here.
import fs from 'node:fs'
import {createHash} from 'node:crypto'
import {fileURLToPath} from 'node:url'
import {resolve} from 'node:path'
const base=fileURLToPath(new URL('../',import.meta.url))
const root=resolve(process.argv[2],'assets')
const out=base+'app/src/main/assets/spectral/'
fs.mkdirSync(out,{recursive:true})
const read=p=>fs.readFileSync(root+'/'+p)
function save(name,bytes){fs.writeFileSync(out+name,bytes)}
function verify(bytes,sha){
 if(createHash('sha256').update(bytes).digest('hex')!==sha)throw Error('Unexpected JTL input')
}
const exe=read('m10r/M10R-meter.exe')
verify(exe,'6b8b263af05b82518e5f813fb6b5d206e6eec375de0a8e2a5a5d0c38fe19cdd6')
const arm=exe.subarray(29264,29264+158096)
verify(arm,'b38850f7a79b1119f4a6f5b1c3a87046635b0b1f2fe8f11e7f4f1b5f18771f65')
save('meter.bin',arm)
function data(n){
 const b=n==='daylight'?read('m9/daylight.npy'):fs.readFileSync(base+'.inputs/npy/'+n+'.npy')
 return b.subarray(10+b.readUInt16LE(8))
}
const doubles=n=>{const b=data(n);return Array.from({length:b.length/8},(_,i)=>b.readDoubleLE(i*8))}
const cm=data('cm'), light=doubles('D65'), gr=doubles('gr_ratio'), xyz=doubles('xyz')
const sum=a=>a.reduce((x,y)=>x+y,0)
const dot=(a,b)=>sum(a.map((x,i)=>x*b[i]))
const white=[0,1,2].map(i=>dot(light,xyz.slice(81*i,81*i+81)))
const grid=data('daylight')
for(const m9 of [true,false]){
 const rows=read(m9?'m9/kaf18500_energy.csv':'m10r/spectral_estimate.csv').toString().trim().split(/\r?\n/).slice(1).map(line=>line.split(',').map(Number))
 const vec=[1,2,3].map(c=>light.map((l,i)=>{
  const nm=380+i*5, k=rows.findIndex(r=>r[0]>=nm)
  if(k<0||rows[0][0]>nm)return 0
  const b=rows[k],a=rows[k-1]
  return l*(b[0]===nm?b[c]:a[c]+(b[c]-a[c])*(nm-a[0])/(b[0]-a[0]))
 }))
 if(!m9){
  const t=i=>cm.readInt32LE(i*4)
  const w=Math.min(1,Math.max(0,(1/6504-1/t(21))/(1/t(10)-1/t(21))))
  vec.forEach((v,c)=>{
   const scale=sum(white.map((x,i)=>x*(w*t(c*3+i)+(1-w)*t(11+c*3+i))))/white[1]/4096/sum(v)
   vec[c]=v.map(x=>x*scale)
  })
 }
 vec.push(vec[1].map((x,i)=>m9?x*gr[i]:x))
 const green=sum(vec[1]), coeff=vec.map(v=>v.map(x=>Math.fround(x/green)))
 const lut=new Float32Array(193*193*4)
 let offset=0
 for(let r=192;r>=0;r--)for(let x=0;x<=192-r;x++){
  for(let c=0;c<4;c++){
   let value=0
   for(let k=0;k<81;k++) value+=grid.readFloatLE(offset+k*4)*coeff[c][k]
   lut[(r*193+x)*4+c]=value
  }
  offset+=81*4
 }
 for(let y=1;y<=192;y++)for(let c=0;c<4;c++){
  const i=(y*193+193-y)*4+c
  lut[i]=lut[i-772]+lut[i-4]-lut[i-776]
 }
 save(m9?'m9.lut':'m10r.lut',Buffer.from(lut.buffer))
}
save('m9.bin',Buffer.concat([read('m9/plane.bin'),read('m9/look-body.bin')]))
save('m10r.bin',Buffer.concat(['isotherms','norm','bradford','inverse','D50','xyz2pro','pro2rgb','tonew','cm','tones','gamma'].map(data)))
