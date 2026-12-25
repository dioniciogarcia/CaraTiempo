// VR3 PCM framing: uint32 sequence, uint8 channels, uint8 depth, uint16 frames,
// followed by interleaved little-endian signed PCM samples.
export const RATE=48000, FRAMES=360, HEADER=8, PACKET_MS=7.5;
export function encodePCM(seq,channels,depth,planes){
 const bytes=depth===24?3:2, n=FRAMES*channels;
 const packet=new ArrayBuffer(HEADER+n*bytes),d=new DataView(packet);
 d.setUint32(0,seq>>>0,true);d.setUint8(4,channels);d.setUint8(5,depth);d.setUint16(6,FRAMES,true);
 let p=HEADER;
 for(let i=0;i<FRAMES;i++)for(let ch=0;ch<channels;ch++){
  const f=Math.max(-1,Math.min(1,planes[ch]?.[i]||0));
  if(bytes===3){const v=Math.round(f*(f<0?8388608:8388607));d.setUint8(p++,v&255);d.setUint8(p++,(v>>8)&255);d.setUint8(p++,(v>>16)&255)}
  else{d.setInt16(p,Math.round(f*(f<0?32768:32767)),true);p+=2}
 }
 return packet
}
export function packetInfo(packet){
 if(!(packet instanceof ArrayBuffer)||packet.byteLength<HEADER)return null;
 const d=new DataView(packet),channels=d.getUint8(4),depth=d.getUint8(5),frames=d.getUint16(6,true);
 if(![1,2].includes(channels)||![16,24].includes(depth)||frames!==FRAMES||packet.byteLength!==HEADER+frames*channels*(depth/8))return null;
 return {seq:d.getUint32(0,true),channels,depth,frames};
}
export function decodePCM(packet){
 const info=packetInfo(packet);if(!info)return null;
 const d=new DataView(packet),planes=Array.from({length:info.channels},()=>new Float32Array(FRAMES));let p=HEADER;
 for(let i=0;i<FRAMES;i++)for(let ch=0;ch<info.channels;ch++){
  let v;
  if(info.depth===24){v=d.getUint8(p)|(d.getUint8(p+1)<<8)|(d.getUint8(p+2)<<16);if(v&0x800000)v-=0x1000000;p+=3;planes[ch][i]=v/(v<0?8388608:8388607)}
  else{v=d.getInt16(p,true);p+=2;planes[ch][i]=v/(v<0?32768:32767)}
 }
 return {...info,planes}
}
