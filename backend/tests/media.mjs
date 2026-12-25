import assert from 'node:assert/strict';
import {VIDEO_PROFILES,opusSDP,capSender,bitrateDelta,cameraConstraints,tuneCamera,speakerMicId} from '../public/media.js';
const src={type:'offer',sdp:'v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111 0\r\na=rtpmap:111 opus/48000/2\r\na=fmtp:111 minptime=10;useinbandfec=1\r\na=rtpmap:0 PCMU/8000\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\na=rtpmap:96 VP8/90000\r\na=fmtp:96 test=1\r\n'};
const desc=opusSDP(src,{bitrate:256000,stereo:true,lowLatency:true});
assert.match(desc.sdp,/maxaveragebitrate=256000/);assert.match(desc.sdp,/useinbandfec=1/);assert.match(desc.sdp,/stereo=1/);assert.match(desc.sdp,/a=ptime:10\r\nm=video/);assert.match(desc.sdp,/a=fmtp:96 test=1/);
const noFmtp=opusSDP({type:'answer',sdp:src.sdp.replace(/a=fmtp:111 .*?\r\n/,'')});assert.match(noFmtp.sdp,/a=fmtp:111 maxaveragebitrate=256000/);
let parameters={encodings:[{}]};assert.equal(await capSender({getParameters:()=>parameters,setParameters:async p=>{parameters=p}},25000000,60),true);
assert.equal(parameters.encodings[0].maxFramerate,60);assert.equal(parameters.encodings[0].maxBitrate,25000000);
assert.equal(cameraConstraints(VIDEO_PROFILES['1080p60'],'user').frameRate.ideal,60);
assert.equal(bitrateDelta({timestamp:1000,bytes:1000},{timestamp:2000,bytes:33000}),256);
console.log('Media video profiles, bitrate math, sender parameters and Opus SDP tests passed.');

assert.equal(parameters.degradationPreference,'maintain-framerate');
let cameraSettings={width:1920,height:1080,frameRate:30},constraints;
const cam={getSettings:()=>cameraSettings,getCapabilities:()=>({frameRate:{min:1,max:60}}),applyConstraints:async c=>{constraints=c;cameraSettings={...cameraSettings,frameRate:60}}};
assert.equal((await tuneCamera(cam,VIDEO_PROFILES['1080p60'],'user')).settings.frameRate,60);
assert.equal(constraints.frameRate.min,50);
assert.equal(speakerMicId([{kind:'audioinput',deviceId:'a',label:'Bluetooth speakerphone'},{kind:'audioinput',deviceId:'b',label:'Speakerphone'}]),'b');
assert.equal(speakerMicId([{kind:'audioinput',deviceId:'a',label:'Microphone'}]),'');
