import assert from 'node:assert/strict';
import {attachRemoteTrack,remotePlayout,configureReceiverBuffer,estimateSync,SyncTracker,syncVideoProfile} from '../public/av-sync.js';
const stream={tracks:[],getTracks(){return this.tracks.slice()},addTrack(t){this.tracks.push(t)},removeTrack(t){this.tracks=this.tracks.filter(v=>v!==t)}};
const audio={kind:'audio'},video={kind:'video'},next={kind:'video'},pcm={id:'pcm'};
attachRemoteTrack(stream,audio);attachRemoteTrack(stream,video);attachRemoteTrack(stream,video);
assert.deepEqual(stream.getTracks(),[audio,video]);
assert.deepEqual(remotePlayout({opus:stream,mode:'opus',video:true}),{video:true,stream});
assert.deepEqual(remotePlayout({opus:stream,mode:'opus',video:false}),{video:false,stream});
assert.deepEqual(remotePlayout({opus:stream,mode:'pcm',pcm,video:false}),{video:false,stream:pcm});
assert.deepEqual(remotePlayout({opus:stream,mode:'pcm',pcm,video:true}),{video:true,stream});
attachRemoteTrack(stream,next);assert.deepEqual(stream.getTracks(),[audio,next]);
const audioReceiver={track:audio,jitterBufferTarget:99},videoReceiver={track:video,jitterBufferTarget:99},unsupported={track:video};
const pc={getReceivers:()=>[audioReceiver,videoReceiver,unsupported]};
configureReceiverBuffer(pc,false,'20');assert.equal(audioReceiver.jitterBufferTarget,20);
configureReceiverBuffer(pc,true,'20');assert.equal(audioReceiver.jitterBufferTarget,null);assert.equal(videoReceiver.jitterBufferTarget,null);
assert.equal(estimateSync({estimatedPlayoutTimestamp:1000},{estimatedPlayoutTimestamp:800}),200);
assert.equal(estimateSync({estimatedPlayoutTimestamp:800},{estimatedPlayoutTimestamp:1000}),-200);
assert.equal(estimateSync({},{}),null);
assert.equal(estimateSync({estimatedPlayoutTimestamp:0},{estimatedPlayoutTimestamp:1000}),null);
console.log('A/V shared stream, exclusive playout, adaptive buffer and sync stats tests passed.');

const tracker=new SyncTracker();
const sample=(n,offset)=>tracker.sample({id:'a',estimatedPlayoutTimestamp:10000+n*1000+offset,jitterBufferEmittedCount:n*48000},{id:'v',estimatedPlayoutTimestamp:10000+n*1000,framesDecoded:n*30});
assert.equal(sample(0,100),null);assert.equal(sample(1,100),null);assert.equal(sample(2,110),null);assert.equal(sample(3,120),110);
assert.equal(sample(3,9000),null); // frozen, not a real offset
assert.equal(sample(4,100),null);assert.equal(sample(5,900),null);assert.equal(sample(6,100),null); // unstable
const max={width:1920,height:1080,fps:60,bitrate:25000000};
assert.deepEqual(syncVideoProfile(max,true),{width:1920,height:1080,fps:30,bitrate:8000000});
assert.deepEqual(syncVideoProfile(max,true,true),{width:1280,height:720,fps:30,bitrate:4000000});
assert.equal(syncVideoProfile(max,false),max);
