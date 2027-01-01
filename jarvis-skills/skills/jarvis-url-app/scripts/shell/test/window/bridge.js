// 1.56 화면과 앱을 잇는 글(CoachJarvis.hostJs·askJs·hearJs)을 진짜 크롬에서: node bridge.js "java -cp <컴파일한 폴더>:<json.jar> app.jarvis.urlapp.Dump"
const {chromium}=require('playwright'),http=require('http'),{execSync}=require('child_process');
(async()=>{
 const page='<body>자비스<iframe id=f src="http://127.0.0.1:8732/other"></iframe><iframe id=g src="/inner"></iframe><script>window.got=[]</script></body>';
 const s1=http.createServer((q,r)=>{r.setHeader('content-type','text/html; charset=utf-8');r.end(q.url.startsWith('/coach')?page:'안쪽')}).listen(8731);
 const s2=http.createServer((q,r)=>{r.setHeader('content-type','text/html; charset=utf-8');r.end('다른 사이트')}).listen(8732);
 const J=JSON.parse(execSync(process.argv[2]+' http://127.0.0.1:8731 '+require('path').join(__dirname,'../../location.js'),{stdio:['ignore','pipe','ignore']}).toString());
 const b=await chromium.launch({args:['--autoplay-policy=no-user-gesture-required']}),c=await b.newContext(),p=await c.newPage();let calls=[],bad=0;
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
 // 1.59 소리: 진짜 소리(1.2초 삐)를 누르지 않고 틀어 본다
 const q=await b.newPage();calls=[];await q.exposeBinding('rawPost',(s,k,t)=>{calls.push([k,t])});
 await q.addInitScript(()=>{window.UrlAppCoachHost={post:(k,t)=>window.rawPost(k,t)}});await q.addInitScript(J.host+'\n'+J.sound);await q.goto('http://127.0.0.1:8731/coach');
 const on=()=>calls.map(x=>JSON.parse(x[1])).filter(x=>x.type==='sound').map(x=>x.on);
 await q.evaluate(()=>{const n=9600,v=new DataView(new ArrayBuffer(44+n*2)),w=(o,s)=>[...s].forEach((c,i)=>v.setUint8(o+i,c.charCodeAt(0)));w(0,'RIFF');v.setUint32(4,36+n*2,true);w(8,'WAVEfmt ');v.setUint32(16,16,true);v.setUint16(20,1,true);v.setUint16(22,1,true);v.setUint32(24,8000,true);v.setUint32(28,16000,true);v.setUint16(32,2,true);v.setUint16(34,16,true);w(36,'data');v.setUint32(40,n*2,true);for(let i=0;i<n;i++)v.setInt16(44+i*2,3000*Math.sin(i/3),true);
  window.v0=()=>v.buffer;window.beep=()=>{const a=new Audio(URL.createObjectURL(new Blob([v.buffer],{type:'audio/wav'})));window.last=a;return a.play().then(()=>'됨',e=>e.name)}});
 ok('화면 밖의 소리(new Audio)도 시작·끝을 안다',await q.evaluate(()=>beep())==='됨'&&(await q.waitForFunction(()=>last.ended),await q.waitForTimeout(80),JSON.stringify(on())==='[true,false]'),on());
 calls=[];await q.evaluate(()=>beep());await q.evaluate(J.quiet);await q.waitForTimeout(80);
 ok('조용히: 나던 소리가 바로 멈춤',await q.evaluate(()=>last.paused&&last.currentTime<1)&&JSON.stringify(on())==='[true,false]',on());
 ok('조용한 동안은 새 소리가 안 나고 화면은 눌러야 들림으로 안다',await q.evaluate(()=>beep())==='NotAllowedError'&&await q.evaluate(()=>last.paused));
 calls=[];await q.evaluate(J.loud);ok('다시 되면 남',await q.evaluate(()=>beep())==='됨');
 await q.evaluate(()=>last.pause());await q.waitForTimeout(50);ok('화면이 스스로 멈춰도 안다',JSON.stringify(on())==='[true,false]',on());
 calls=[];await q.evaluate(async()=>{window.cx=new AudioContext();await cx.resume();const f=cx.createBuffer(1,48000*2,48000);window.sb=cx.createBufferSource();sb.buffer=f;sb.connect(cx.destination);sb.addEventListener('ended',()=>window.sbEnd=performance.now());window.sb0=performance.now();sb.start()});
 await q.evaluate(J.quiet);await q.waitForFunction(()=>window.sbEnd);await q.waitForTimeout(50);ok('WebAudio 로 틀어도 멈춤',await q.evaluate(()=>sbEnd-sb0<1500)&&JSON.stringify(on())==='[true,false]',on());
 const own=()=>calls.map(x=>JSON.parse(x[1])).filter(x=>x.type==='sound'&&x.on).map(x=>x.own),cut=()=>calls.filter(x=>JSON.parse(x[1]).type==='cut').length;
 ok('1.70 WebAudio 만 앱이 초점을 잡는 소리',JSON.stringify(own())==='[true]',own());
 calls=[];await q.evaluate(J.loud);await q.evaluate(()=>beep());await q.waitForFunction(()=>last.ended);await q.waitForTimeout(80);ok('1.70 읽어 주는 소리는 화면이 초점을 잡음, 다 읽은 것은 끊김이 아님',JSON.stringify(own())==='[false]'&&cut()===0,calls);
 calls=[];await q.evaluate(()=>beep());await q.evaluate(()=>last.pause());await q.waitForTimeout(80);ok('1.72 화면이 스스로 멈춘 것은 끊김이 아님',cut()===0,calls);
 calls=[];await q.evaluate(()=>beep());await q.evaluate(()=>last.dispatchEvent(new Event('pause')));await q.waitForTimeout(80);ok('1.70 밖에서 멈추면 알린다',cut()===1,calls);
 calls=[];await q.evaluate(()=>{const a=window.last=new Audio(URL.createObjectURL(new Blob([v0()],{type:'audio/wav'})));a.loop=true;return a.play()});await q.evaluate(()=>{last.loop=false;last.pause()});await q.waitForTimeout(80);ok('1.72 읽기 전에 튼 소리 없는 소리를 끈 것도 끊김이 아님',cut()===0,calls);
 calls=[];await q.evaluate(()=>beep());await q.evaluate(J.quiet);await q.waitForTimeout(80);ok('1.70 앱이 멈춘 것은 끊김이 아님',cut()===0,calls);await q.evaluate(J.loud);
 await q.evaluate(J.ear);await q.evaluate(()=>{window.coachEar=o=>{window.ear=JSON.stringify(o)}});await q.evaluate(J.ear);ok('1.72 듣는지 알린다 (함수가 없어도 괜찮음)',await q.evaluate(()=>ear)==='{"on":false,"why":"resting"}');
 ok('1.70 들은 말: 함수가 없으면 none',await q.evaluate(J.heard)==='none');
 await q.evaluate(()=>{window.coachHeard=o=>{window.got=o.text;return /알겠/.test(o.text)}});ok('1.70 들은 말을 넘기고 멈췄는지 안다',await q.evaluate(J.heard)==='true'&&await q.evaluate(()=>got)==='응 "알겠어" 고마워');
 for(const f of q.frames().slice(1)) ok('소리 다리가 안쪽 창에는 없음 '+new URL(f.url()).pathname,await f.evaluate(()=>typeof window.__urlappSound==='undefined'));
 await p.goto('http://127.0.0.1:8732/coach');ok('다른 사이트에는 없음',await p.evaluate(()=>typeof window.CoachHost==='undefined'&&typeof window.urlappGetLocation==='undefined'));
 await b.close();s1.close();s2.close();console.log(bad?'실패 '+bad:'모두 통과');process.exit(bad?1:0)
})()
