const fs=require('fs'),vm=require('vm'),assert=require('assert');
const html=fs.readFileSync('resources/index.html','utf8');
class El{
 constructor(){this.dataset={};this.value='';this.children=[];this.classList={toggle(){},add(){},remove(){}};this.clientWidth=600;this.clientHeight=150}
 append(...n){this.children.push(...n)}
 replaceChildren(...n){this.children=n}
 showModal(){this.open=true} close(){this.open=false} focus(){} reset(){} querySelector(){return this.children[1]} pause(){}
 removeAttribute(){}
 getContext(){return new Proxy({},{get:()=>()=>({addColorStop(){}})})}
}
const dom=Object.fromEntries(Array.from(html.matchAll(/id="([^"]+)"/g),x=>[x[1],new El()]));
dom.mine.hidden=true;
const doc={getElementById:id=>dom[id],createElement:()=>new El(),querySelectorAll:()=>[]}
let calls=[],song={id:'a',title:'Test',frames:96000,status:'private'};
let data={incoming:[{...song,name:'Bob',bytes:1000,expires:Date.now()+1000}],created:true,tracks:[song],items:['a'],lists:[],selected:'a',position:0,volume:80,personal:true,paused:false};
const context={document:doc,performance,ResizeObserver:class{observe(){}},sessionStorage:{volna:'ok'},location:{},localStorage:{flakes:'no'},Option:class{},setInterval(){},setTimeout(){},cancelAnimationFrame(){},fetch:async(url,opt)=>{
 calls.push(url);
 let d=url==='/state'?{admin:true,requests:true,queue:[]}:url==='/mine/state'?{created:false}:url==='/review/catalog'?[{name:'Alex',owner:'1',tracks:[{...song,status:'pending'}]}]:url.startsWith('/mine/')?data:[];
 return {ok:true,json:async()=>d}
}};
vm.runInNewContext(html.split('<script>')[1].split('</script>')[0],context);
(async()=>{
 await new Promise(setImmediate);dom.myTab.onclick();await new Promise(setImmediate);
 assert(!dom.mine.hidden&&!dom.intro.hidden);
 await dom.createMine.onclick();assert.equal(dom.myTitle.textContent,'Test');
 await dom.myPlay.onclick();assert(calls.includes('/mine/pause'));
 assert(!dom.inbox.hidden);assert(dom.incomingRows.children.length===1);
 const btn=dom.myRows.children[0].children[2].children[1];assert.equal(btn.textContent,'Передать песню другу');btn.onclick();
 assert(dom.shareDialog.open);dom.friendName.value='Alex';await dom.sendGift.onsubmit({preventDefault(){}});
 assert(calls.includes('/mine/share')&&!dom.shareDialog.open);
 await dom.incomingRows.children[0].children[2].children[0].onclick();assert(calls.includes('/mine/accept'));
 await dom.reviewTab.onclick();assert(dom.mine.hidden&&dom.common.hidden&&!dom.review.hidden);assert.equal(dom.reviewRows.children.length,1);
 console.log('UI PASS',calls)
})();
