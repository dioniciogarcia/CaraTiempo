// Where your own picture floats. The place is kept as a fraction of the free room, not as pixels, so it
// stays in the same relative place when the phone turns, the window changes or another call starts.
const part=v=>Number.isFinite(v)?Math.min(1,Math.max(0,v)):null;
export const HOME={x:1,y:1};
export function readSpot(value){const x=part(value?.x),y=part(value?.y);return x===null||y===null?{...HOME}:{x,y}}
// `area` is the usable part of the screen {left,top,right,bottom}; `size` is the picture {width,height}.
export function toPixels(spot,area,size){
 const w=Math.max(0,area.right-area.left-size.width),h=Math.max(0,area.bottom-area.top-size.height);
 return {left:Math.round(area.left+w*spot.x),top:Math.round(area.top+h*spot.y)};
}
export function toSpot(left,top,area,size){
 const w=area.right-area.left-size.width,h=area.bottom-area.top-size.height;
 return {x:w>0?part((left-area.left)/w):1,y:h>0?part((top-area.top)/h):1};
}
// Moves the picture off anything it would cover, by the shortest way that still fits on the screen.
export function avoid(at,size,area,blocks,gap=12){
 let {left,top}=inside(at.left,at.top,area,size);
 for(const b of blocks){
  if(left>=b.right+gap||left+size.width<=b.left-gap||top>=b.bottom+gap||top+size.height<=b.top-gap)continue;
  const ways=[[left,b.top-gap-size.height],[b.right+gap,top],[b.left-gap-size.width,top],[left,b.bottom+gap]]
   .filter(([x,y])=>{const p=inside(x,y,area,size);return p.left===x&&p.top===y})
   .sort((m,n)=>Math.abs(m[0]-left)+Math.abs(m[1]-top)-Math.abs(n[0]-left)-Math.abs(n[1]-top));
  if(ways.length)[left,top]=ways[0];
 }
 return {left,top};
}
// Keeps a picture that is being dragged completely inside.
export function inside(left,top,area,size){
 return {left:Math.max(area.left,Math.min(left,Math.max(area.left,area.right-size.width))),top:Math.max(area.top,Math.min(top,Math.max(area.top,area.bottom-size.height)))};
}
