const C=require('crypto'),{spawnSync}=require('child_process');
const md5=s=>C.createHash('md5').update(s).digest('hex');
const t=Date.now(),s=Math.floor(t/1000),q='device_platform=android&os=android&ssmix=a&_rticket='+t+'&channel=tengxun_8478_64&aid=8478&app_name=luna&version_code=100206030&version_name=20.6.0&manifest_version_code=100206030&update_version_code=100206030&resolution=1600*900&dpi=240&device_brand=SAMSUNG&language=zh&os_api=35&os_version=15&ac=wifi&package=com.luna.music&charge=0&save_power=0&font_size=1.00&luna_apk_type=normal_apk&luna_first_launch_apk_type=normal_apk&output_device_type=Phone&diversion_channel_name=tengxun_8478_64&is_car_play=0&battery=0.70&network_speed=332&volume=1.00&hybrid_version_code=100206030&brightness=0.08&tz_name=Asia%2FShanghai&tz_offset=28800&need_personal_recommend=1&is_teen_mode=0&sim_region=cn&android_device_type=pad&iid=1&device_id=1';
const b=JSON.stringify({ab_param:'{"enable_search_all_video":1,"enable_search_video":1}',q:(process.argv[2]==='--config'?process.argv[3]:process.argv[2])||'测试',search_id:''+t+Math.random().toString(16).slice(2),search_method:'input',search_scene:'main'});
const stub=md5(b),hex=h=>h.match(/../g).map(x=>parseInt(x,16));
const v=[...hex(md5(q).slice(0,8)),...hex(stub.slice(0,8)),...Array(8).fill(0),...hex(s.toString(16).padStart(8,'0'))],k=[30,64,224,217,147,69,0,180],a=Array.from({length:256},(_,i)=>i);let tmp=null;
for(let i=0;i<256;i++){let x=i?tmp??a[i-1]:0;if(x===85&&i!==1&&tmp!==85)x=0;const z=(x+i+k[i%8])%256;tmp=z<i?z:null;a[i]=a[z]}
const copy=a.slice();let prev=0;for(let i=0;i<20;i++){const z=(a[i+1]+prev)%256;prev=z;const d=copy[z];copy[i+1]=d;v[i]^=copy[d*2%256]}
for(let i=0;i<20;i++){let z=((v[i]>>>4)|(v[i]<<4))&255;z^=v[(i+1)%20];let rev=0;for(let j=0;j<8;j++)rev=(rev<<1)|((z>>>j)&1);v[i]=~(rev^20)&255}
const g='0404b4d94000'+v.map(x=>x.toString(16).padStart(2,'0')).join('');
const h={'Accept':'application/json','User-Agent':'com.luna.music/100206030 (Linux; U; Android 15; zh_CN; Unknown; Build/SQ1A.220205.002;tt-ok/3.12.13.19)','x-ss-req-ticket':''+t,'x-luna-api-version':'2023-01-04','x-luna-is-background-req':'0','x-luna-personal-recommend-status':'1','x-luna-base-mode':'0','x-luna-teen-mode':'0','x-webcast-sdk-version':'4370','x-luna-is-login':'0','x-luna-is-android-pad':'1','x-vc-bdturing-sdk-version':'4.0.5.cn','sdk-version':'2','x-ss-stub':stub,'X-Gorgon':g,'X-Khronos':''+s,'Content-Type':'application/json; charset=utf-8'};
const args=['-i','-sS','--request','POST','https://api.qishui.com/luna/search/track?'+q,...Object.entries(h).flatMap(([k,v])=>['--header',k+': '+v]),'--data-raw',b];
if(process.argv[2]==='--config'){
  const quote=x=>'"'+x.replaceAll('\\','\\\\').replaceAll('"','\\"')+'"';
  console.log(['request = "POST"','url = '+quote(args[4]),...Object.entries(h).map(([k,v])=>'header = '+quote(k+': '+v)),'data-raw = '+quote(b)].join('\n'));
}else if(process.env.DRY_RUN)console.log(JSON.stringify(args));else process.exit(spawnSync('curl',args,{stdio:'inherit'}).status??1);
