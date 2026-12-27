// 1.56 화면과 앱을 잇는 글(CoachJarvis.hostJs·askJs·hearJs)을 진짜 크롬에서: node bridge.js "java -cp <컴파일한 폴더>:<json.jar> app.jarvis.urlapp.Dump"
const {chromium}=require('playwright'),http=require('http'),{execSync}=require('child_process');
(async()=>{
 const page='<body>자비스<iframe id=f src="http://127.0.0.1:8732/other"></iframe><iframe id=g src="/inner"></iframe><script>window.got=[]</script></body>';
 const s1=http.createServer((q,r)=>{r.setHeader('content-type','text/html; charset=utf-8');r.end(q.url.startsWith('/coach')?page:'안쪽')}).listen(8731);
 const s2=http.createServer((q,r)=>{r.setHeader('content-type','text/html; charset=utf-8');r.end('다른 사이트')}).listen(8732);
 const J=JSON.parse(execSync(process.argv[2]+' http://127.0.0.1:8731 '+require('path').join(__dirname,'../../location.js'),{stdio:['ignore','pipe','ignore']}).toString());
 const b=await chromium.launch(),c=await b.newContext(),p=await c.newPage();let calls=[],bad=0;
 const ok=(n,x,d)=>{console.log((x?'통과 ':'[실패] ')+n+(x?'':' — '+JSON.stringify(d)));if(!x)bad++};
 // 안드로이드의 통로처럼 모든 창에 보이는 진짜 통로
 await c.exposeBinding('rawPost',(s,k,t)=>{calls.push([k,t,s.frame.url()])});
 await c.addInitScript(()=>{window.UrlAppCoachHost={post:(k,t)=>window.rawPost(k,t)}});
 await c.addInitScript(()=>{window.UrlAppLocation={state:k=>k==='KEY'?'{"permission":"granted","enabled":true}':'{}',get:(k,id,ms)=>{window.rawPost(k,'place '+id+' '+ms)}}});
 await c.addInitScript(J.host+'\n'+J.place);
 await p.goto('http://127.0.0.1:8731/coach?theme=dark');
 ok('자비스 맨 위 화면에는 CoachHost.post',await p.evaluate(()=>typeof window.CoachHost?.post==='function'));
 for(const f of p.frames().slice(1)) ok('안쪽 창에는 없음 '+new URL(f.url()).port+new URL(f.url()).pathname,await f.evaluate(()=>typeof window.CoachHost==='undefined'));
 await p.evaluate(()=>{CoachHost.post(JSON.stringify({type:'close'}));CoachHost.post({type:'mic'})});await p.waitForTimeout(50);
 ok('알림이 열쇠와 함께 감',calls.length===2&&calls.every(x=>x[0]==='KEY')&&calls[1][1]==='{"type":"mic"}',calls);
 ok('맨 위 화면도 열쇠는 못 읽음',await p.evaluate(()=>!('KEY' in window)&&!CoachHost.post.k&&!Object.values(CoachHost).some(v=>v==='KEY')));
 ok('화면이 아직이면 0',await p.evaluate(J.ask)==='0'&&await p.evaluate(J.on)==='0');
 await p.evaluate(()=>{window.coachAsk=(t,o)=>{got.push([t,o]);return Promise.reject(new Error('x'))};window.coachHear=o=>got.push(o)});
 let err=0;p.on('pageerror',()=>err++);p.on('dialog',d=>{err++;d.dismiss()});
 ok('넘김 1',await p.evaluate(J.on)==='1'&&await p.evaluate(J.off)==='1'&&await p.evaluate(J.ask)==='1');await p.waitForTimeout(50);
 const g=await p.evaluate(()=>got);
 ok('들은 글이 글자 하나까지 그대로',g[0].on===true&&g[0].text===J.said&&g[1].on===false&&g[2][0]===J.said&&g[2][1].voice===true&&g[2][1].speak===false,g);
 ok('글이 코드로 돌지 않고 오류도 없음',err===0,err);
 await p.evaluate(()=>{window.coachAsk=()=>{throw 1}});ok('화면이 받다가 멈추면 2',await p.evaluate(J.ask)==='2');
 // 1.58 떠 있는 창·위치
 ok('화면이 모르면 0',await p.evaluate(J.max)==='0');
 await p.evaluate(()=>{window.fl=[];window.coachFloat=o=>fl.push(o)});await p.evaluate(J.max);await p.evaluate(J.fold);
 ok('높이·접기',JSON.stringify(await p.evaluate(()=>fl))==='[{"max":420,"mini":false},{"mini":true}]');
 ok('글 칸을 놓는다',await p.evaluate(b=>{const i=document.body.appendChild(document.createElement('input'));i.focus();const was=document.activeElement===i;eval(b);return was&&document.activeElement!==i},J.blur));
 ok('위치 함수는 맨 위 화면에',await p.evaluate(()=>typeof urlappGetLocation==='function'&&urlappLocationState().permission==='granted'));
 for(const f of p.frames().slice(1)) ok('위치 함수가 안쪽 창에는 없음 '+new URL(f.url()).pathname,await f.evaluate(()=>typeof window.urlappGetLocation==='undefined'));
 calls=[];const at=p.evaluate(()=>urlappGetLocation(5000));await p.waitForTimeout(50);
 ok('열쇠와 함께 한 번 묻는다',calls.length===1&&calls[0][0]==='KEY'&&calls[0][1]==='place l1 5000',calls);
 await p.evaluate(()=>{window.__urlappLocationDone('l1',{lat:37.1,lon:127.2,accuracy:12})});ok('잰 위치가 온다',JSON.stringify(await at)==='{"lat":37.1,"lon":127.2,"accuracy":12}');
 await p.goto('http://127.0.0.1:8732/coach');ok('다른 사이트에는 없음',await p.evaluate(()=>typeof window.CoachHost==='undefined'&&typeof window.urlappGetLocation==='undefined'));
 await b.close();s1.close();s2.close();console.log(bad?'실패 '+bad:'모두 통과');process.exit(bad?1:0)
})()
