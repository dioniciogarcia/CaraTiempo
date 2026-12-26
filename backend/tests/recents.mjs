// The Recents list on the website: grouping, words and durations. No browser needed.
import assert from 'node:assert/strict';
globalThis.document={addEventListener(){},getElementById:()=>null};
const {groupCalls,dayTitle,duration,kindOf,isMissed,recentsText}=await import('../public/recents.js');
const t=l=>k=>recentsText[l][k]??k,at=(d,h,m=0)=>new Date(2026,11,d,h,m).getTime(),now=at(25,9);
let n=0;const call=(who,created,status='completed',x={})=>({id:'i'+n++,userId:who,username:who,created,status,outgoing:false,video:false,duration:0,...x});
const days=groupCalls([call('lucy',at(25,8,3),'missed'),call('lucy',at(25,8,2),'missed'),call('lucy',at(25,8,1),'declined'),call('lucy',at(25,8),'completed'),call('randy',at(25,0,1)),call('lucy',at(24,23,59),'missed'),call('lucy',at(20,12))]);
assert.deepEqual(days.map(d=>d.groups.map(g=>g.length)),[[2,1,1,1],[1],[1]],'only identical results share a line, and never across midnight');
assert.deepEqual(days.map(d=>dayTitle(d.time,t('en'),'en',now)),['Today','Yesterday','Sunday, December 20']);
assert.equal(dayTitle(at(20,12),t('es'),'es',now),'Domingo, 20 de diciembre');assert.match(dayTitle(new Date(2025,2,2).getTime(),t('en'),'en',now),/2025/);
assert.equal(isMissed(call('a',now,'missed',{outgoing:true})),false);assert.equal(t('en')(kindOf(call('a',now,'missed',{outgoing:true}))[0]),'No answer');
for(const l of ['en','es'])for(const status of ['completed','missed','declined','cancelled','busy','failed','something-new'])for(const outgoing of [true,false]){const [short,long]=kindOf({status,outgoing});for(const k of [short,long+'Voice',long+'Video'])assert.ok(recentsText[l][k],l+' '+k)}
assert.deepEqual(Object.keys(recentsText.en).sort(),Object.keys(recentsText.es).sort());
assert.equal(duration(45,t('en')),'45 sec');assert.equal(duration(725,t('en')),'12 min 5 sec');assert.equal(duration(725,t('en'),true),'12 min');assert.equal(duration(3665,t('en')),'1 hr 1 min');
console.log('Recents list tests passed: grouping, days, both languages, missed calls and durations.');
