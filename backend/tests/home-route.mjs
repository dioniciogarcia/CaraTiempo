import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
const script=readFileSync(new URL('../public/home-route.js',import.meta.url),'utf8');
function route(url,invite=null){
 const u=new URL(url,'https://example.test');let destination=null,hidden=false;
 vm.runInNewContext(script,{URLSearchParams,location:{search:u.search,hash:u.hash,replace:path=>destination=path},sessionStorage:{getItem:()=>invite},document:{documentElement:{classList:{add:()=>hidden=true}}}});
 return {destination,hidden};
}
assert.deepEqual(route('/'),{destination:'/accounts',hidden:true});
assert.deepEqual(route('/?utm_source=chatgpt.com'),{destination:'/accounts',hidden:true});
assert.deepEqual(route('/?room=1'),{destination:null,hidden:false});
assert.deepEqual(route('/?call=11111111-2222-3333-4444-555555555555'),{destination:null,hidden:false});
assert.deepEqual(route('/#invite='+'a'.repeat(64)),{destination:null,hidden:false});
assert.deepEqual(route('/','a'.repeat(64)),{destination:null,hidden:false});
assert.deepEqual(route('/?call=invalid'),{destination:'/accounts',hidden:true});
const manifest=JSON.parse(readFileSync(new URL('../public/manifest.json',import.meta.url),'utf8'));
assert.equal(manifest.start_url,'/accounts');assert.equal(manifest.id,'/');
const lobby=readFileSync(new URL('../public/accounts.html',import.meta.url),'utf8');
assert.match(lobby,/href="\/\?room=1"/);assert.match(lobby,/id="incoming".*aria-live="polite"/);
console.log('Home routing, existing contact/invite URLs, legacy room, PWA and incoming panel passed.');
