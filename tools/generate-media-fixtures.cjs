'use strict';
// Real sharp + the pinned Node upload function; only its S3 transport is replaced with a memory sink.
const {execFileSync}=require('node:child_process');
const fs=require('node:fs'),path=require('node:path'),os=require('node:os'),vm=require('node:vm');
const commit='735a12d3fe1001453d4e97cc58448fa77a7cd2f1';
const source=execFileSync('git',['-C',path.resolve(process.argv[2]||'../Repos/new-app-server'),'show',`${commit}:utils/aws/upload.js`],{encoding:'utf8'});
const start=source.indexOf('const awsUpload = async ('),end=source.indexOf('// Function to Get AWS File as Stream',start);
if(start<0||end<start)throw new Error('Pinned upload function not found');
const sharp=require(path.join(process.env.NODE_REFERENCE_MODULES||path.join(os.homedir(),'vedicmeet-build/node-reference/node_modules'),'sharp'));
// This is the resolved pnpm-lock.yaml version in the pinned production Git object,
// not merely the looser ^0.34.3 package.json declaration.
if(sharp.versions.sharp!=='0.34.5')throw new Error('Reference sharp must match pinned production pnpm lock: 0.34.5');
(async()=>{
 const cases=[];
 for(const format of ['png','jpeg','webp'])for(const [width,height,alpha]of [[32,16,1],[16,32,1],[16,16,.5],[2560,1280,1]]){
  const bytes=await sharp({create:{width,height,channels:4,background:{r:32,g:64,b:128,alpha}}}).toFormat(format).toBuffer();
  let params;
  const context=vm.createContext({console:{log(){},error(){}},Buffer,Promise,path:path.posix,sharp,uuidv4:()=> 'test-uuid',
   AWS_CREDS:{ACCESS_KEY:'test',SECRET_KEY:'test',REGION:'ap-south-1',S3_BUCKET:'test-bucket',PROJECT_NAME:'Vedic_Meet'},
   AWS:{S3:class {upload(input,callback){params=input;callback(null,{Key:input.Key});}}}});
  const upload=vm.runInContext(source.slice(start,end)+'\nawsUpload;',context);
  const name='profile.'+format;await upload({file:{name,mimetype:'image/'+format,data:bytes},folder:'cons'});
  const metadata=await sharp(params.Body).metadata(),stats=await sharp(params.Body).stats();
  cases.push({name,contentType:params.ContentType,inputBase64:bytes.toString('base64'),outputBase64:params.Body.toString('base64'),
   nodeKey:params.Key,width:metadata.width,height:metadata.height,mean:stats.channels.slice(0,3).map(c=>c.mean)});
 }
 fs.writeFileSync('src/test/resources/media-upload-node-735a12d.json',JSON.stringify({sourceCommit:commit,sharpVersion:sharp.versions.sharp,libvipsVersion:sharp.versions.vips,cases},null,2)+'\n');
 process.stdout.write(`Generated ${cases.length} real Node/sharp image-upload fixtures\n`);
})().catch(error=>{process.stderr.write(error.stack+'\n');process.exitCode=1;});
