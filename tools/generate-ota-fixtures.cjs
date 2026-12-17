'use strict';
// Execute pinned routers + BundleStorage, with synthetic ports only. No source module require.
const {execFileSync}=require('child_process'),fs=require('fs'),path=require('path'),vm=require('vm'),crypto=require('crypto');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(__dirname,'../../Repos/new-app-server');
const source=file=>execFileSync('git',['--no-optional-locks','-C',repo,'show',ref+':'+file],{encoding:'utf8'});
const routerSource=source('rest-apis/modules/app-updates.js'),storageSource=source('utils/classes/bundle-storage.js');
const root='/synthetic/update-bundles',instant='2026-01-02T03:04:05.678Z';
const cases=[];
const add=(name,method,url,setup={})=>cases.push({name,method,url,...setup});
for(const platform of ['android','ios']){
 add(platform+' missing','GET','/index.'+platform+'.bundle');
 add(platform+' binary','GET','/index.'+platform+'.bundle',{files:{['index.'+platform+'.bundle']:'const x = "✓";'}});
 add(platform+' empty buffer','GET','/index.'+platform+'.bundle',{files:{['index.'+platform+'.bundle']:''}});
 add(platform+' checksum','GET','/checksum/:platform',{params:{platform},files:{['index.'+platform+'.bundle']:'const x = "✓";'}});
 add(platform+' checksum missing','GET','/checksum/:platform',{params:{platform}});
 add(platform+' upload missing','POST','/upload-'+platform+'-bundle');
 add(platform+' upload empty','POST','/upload-'+platform+'-bundle',{upload:''});
 add(platform+' upload','POST','/upload-'+platform+'-bundle',{upload:'bundle-body',uploadName:'../release.bundle'});
 add(platform+' duplicate bundle fields','POST','/upload-'+platform+'-bundle',{upload:'bundle-body',duplicateBundle:true});
 add(platform+' save failure','POST','/upload-'+platform+'-bundle',{upload:'bundle-body',saveFailure:true});
}
for(const platform of ['ANDROID','windows','../android',''])add('bad checksum '+platform,'GET','/checksum/:platform',{params:{platform}});
add('manifest missing','GET','/manifest.json');add('manifest empty','GET','/manifest.json',{files:{'manifest.json':''}});
for(const value of [{version:'2',androidBundleUrl:'old-a',iosBundleUrl:'old-i'},null,false,0,'hello',[],[1,2]])add('manifest root '+JSON.stringify(value),'GET','/manifest.json',{files:{'manifest.json':JSON.stringify(value)}});
add('manifest corrupt','GET','/manifest.json',{files:{'manifest.json':'{broken'}});
add('manifest cached','GET','/manifest.json',{cache:{'app:manifest:android':{version:'cached'}},query:{platform:'android'}});
add('manifest CDN','GET','/manifest.json',{cdn:'https://cdn.test///',files:{'manifest.json':'{"version":"2"}'}});
add('manifest local directory error','GET','/manifest.json',{files:{'manifest.json':{directory:true}}});
add('status empty','GET','/status');add('status populated','GET','/status',{files:{'manifest.json':'{"version":"2"}','index.android.bundle':'body'}});
add('status corrupt','GET','/status',{files:{'manifest.json':'{broken'}});add('health','GET','/health');
add('theme manifest missing','GET','/theme/manifest.json');
for(const value of [{version:'2',themeUrl:'old'},null,false,3,'hello',[],[1]])add('theme manifest root '+JSON.stringify(value),'GET','/theme/manifest.json',{files:{'themes/manifest.json':JSON.stringify(value)}});
add('theme config missing','GET','/theme/theme.json');
for(const value of [{colors:{primary:'red'}},null,false,0,[],[1],'hello'])add('theme config '+JSON.stringify(value),'GET','/theme/theme.json',{files:{'themes/theme.json':JSON.stringify(value)}});
add('theme cache','GET','/theme/theme.json',{cache:{'theme:config:v2':{cached:true}},query:{version:'v2'}});
add('theme config corrupt','GET','/theme/theme.json',{files:{'themes/theme.json':'{'}});
add('theme status absent','GET','/theme/status');
for(const value of [null,false,0,{},[]])add('theme status '+JSON.stringify(value),'GET','/theme/status',{files:{'themes/manifest.json':'{"version":"2"}','themes/theme.json':JSON.stringify(value)}});
for(const value of [undefined,null,false,0,'',{},[],1,'2'])add('generate version '+JSON.stringify(value),'POST','/generate-manifest',{body:value===undefined?{}:{version:value},files:{'index.android.bundle':'body'}});
add('generate without android','POST','/generate-manifest',{body:{version:'2',description:'',minVersionSupported:''}});
add('generate CDN','POST','/generate-manifest',{cdn:'https://cdn.test/',body:{version:'2',description:'release',minVersionSupported:'1.5'},files:{'index.android.bundle':''}});
for(const value of [undefined,null,false,0,'',{},[],1,'theme'])add('theme upload config '+JSON.stringify(value),'POST','/theme/upload',{body:{...(value===undefined?{}:{themeConfig:value}),version:'2'}});
add('theme upload version missing','POST','/theme/upload',{body:{themeConfig:{}}});
add('theme upload minimum','POST','/theme/upload',{body:{themeConfig:{minVersionSupported:'2'},version:'3',description:'Brand'}});
add('clear directory error','DELETE','/clear',{files:{'index.android.bundle':'body','manifest.json':'{}'}});
const fakeDate=class extends Date{constructor(...v){super(...(v.length?v:[instant]));}static now(){return Date.parse(instant);}};
async function run(test){
 const files=new Map(),dirs=new Set([root,root+'/themes']),events=[],cache=new Map(Object.entries(test.cache||{})),handlers=new Map();
 for(const [name,value]of Object.entries(test.files||{})){if(value&&value.directory)dirs.add(root+'/'+name);else files.set(root+'/'+name,Buffer.from(value));}
 const fakeFs={existsSync:p=>files.has(p)||dirs.has(p),mkdirSync:p=>{dirs.add(p);},readFileSync:(p,enc)=>{if(!files.has(p))throw Error('SYNTHETIC_READ_FAILURE');return enc?files.get(p).toString(enc):files.get(p);},writeFileSync:(p,b)=>{files.set(p,Buffer.isBuffer(b)?b:Buffer.from(b));},statSync:p=>({size:files.get(p).length,mtime:new fakeDate()}),readdirSync:p=>[...files.keys(),...dirs].filter(n=>n.startsWith(p+'/')&&!n.slice(p.length+1).includes('/')).map(n=>n.slice(p.length+1)).sort(),unlinkSync:p=>{if(dirs.has(p))throw Error('SYNTHETIC_DIRECTORY');files.delete(p);}};
 const constants={AWS_CREDS:{},BUNDLE_STORAGE:{USE_S3:false,S3_PREFIX:'ota',CDN_BASE_URL:test.cdn||''},NODE_ENV:'qa'};
 const common={Buffer,console:{log(){},error(){}},Date:fakeDate,process:{cwd:()=>'/synthetic',version:'fixture-node',platform:'fixture-platform',arch:'fixture-arch',uptime:()=>1.25}};
 const storage={exports:{}};vm.runInNewContext(storageSource,{...common,module:storage,require:n=>({'fs':fakeFs,'path':path.posix,'crypto':crypto,'aws-sdk':{},'../_constant':constants}[n]??(()=>{throw Error('UNEXPECTED_REQUIRE '+n)})())},{timeout:2000});
 const cachePort={get:async k=>{events.push(['get',k]);return cache.get(k);},set:async(k,v,ttl)=>{events.push(['set',k,ttl]);cache.set(k,v);return true;},invalidate:async k=>{events.push(['invalidate',k]);return true;}};
 const router={};for(const method of ['get','post','delete'])router[method]=(url,fn)=>handlers.set(method.toUpperCase()+' '+url,fn);
 const mod={exports:{}};vm.runInNewContext(routerSource,{...common,module:mod,require:n=>({'express':{Router:()=>router},'path':path.posix,'fs':fakeFs,'crypto':crypto,'../../utils/_constant':constants,'../../utils/classes/cache':cachePort,'../../utils/classes/bundle-storage':storage.exports}[n]??(()=>{throw Error('UNEXPECTED_REQUIRE '+n)})())},{timeout:2000});
 let code=200,body,headers={};const res={status:n=>{code=n;return res;},json:v=>{body=JSON.parse(JSON.stringify(v));return res;},send:v=>{body={base64:Buffer.from(v).toString('base64')};return res;},setHeader:(k,v)=>{headers[k]=v;}};
 const req={body:test.body||{},query:test.query||{},params:test.params||{},secure:false,headers:{host:'ota.test','x-forwarded-proto':'https'}};
 if(Object.hasOwn(test,'upload')){let b=Buffer.from(test.upload),file={name:test.uploadName||'release.bundle',size:b.length,mv:(target,cb)=>{if(test.saveFailure){cb(Error('SYNTHETIC_SAVE_FAILURE'));return;}fakeFs.writeFileSync(target,b);cb();}};req.files={bundle:test.duplicateBundle?[file,file]:file};}
 await handlers.get(test.method+' '+test.url)(req,res);
 const changed={};for(const [file,bytes]of files){let name=file.slice(root.length+1);if(name.endsWith('.json')){try{changed[name]=JSON.parse(bytes.toString());}catch{changed[name]={raw:bytes.toString()};}}else changed[name]={base64:bytes.toString('base64')};}
 return {...test,response:{status:code,headers,body},events,filesAfter:changed};
}
(async()=>{const results=[];for(const c of cases)results.push(await run(c));const formatSource=routerSource.match(/function formatFileSize\(bytes\) \{[\s\S]*?\n\}/)?.[0];if(!formatSource)throw Error('Pinned formatting helper changed');const format=vm.runInNewContext('('+formatSource+')',{}, {timeout:1000});const formatting=[0,1,1023,1024,1025,1048575,1048576,52428800].map(bytes=>({bytes,text:format(bytes)}));fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/ota-node-735a12d.json'),JSON.stringify({sourceCommit:ref,routerSha256:crypto.createHash('sha256').update(routerSource).digest('hex'),storageSha256:crypto.createHash('sha256').update(storageSource).digest('hex'),scope:'Actual pinned Node handlers AND BundleStorage with synthetic FS/cache/runtime; not real Node middleware/S3/network/mobile. Only documented diagnostics/runtime/path/time normalization is allowed.',cases:results,formatting},null,2)+'\n');console.log('Generated '+results.length+' OTA source-handler observations and '+formatting.length+' actual source formatting cases');})().catch(e=>{console.error(e);process.exitCode=1;});
