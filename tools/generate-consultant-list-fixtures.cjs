'use strict';
// Evaluate ONLY the immutable consultantList function, never require the Node app/config.
const {execFileSync}=require('child_process'),fs=require('fs'),path=require('path'),vm=require('vm'),crypto=require('crypto');
const ref='735a12d3fe1001453d4e97cc58448fa77a7cd2f1',repo=path.resolve(__dirname,'../../Repos/new-app-server');
const raw=execFileSync('git',['--no-optional-locks','-C',repo,'show',ref+':utils/classes/user.js'],{encoding:'utf8'});
const start=raw.indexOf('  async consultantList(input, type, user) {'),end=raw.indexOf('  /**\n   * Method: likeLiveEvent',start);
if(start<0||end<start)throw Error('SOURCE_MARKER_MISSING');
const method=raw.slice(start,end).trim(),functionText=method.replace(/^async consultantList/,'async function');
class ObjectId{constructor(value){this.hex=(value instanceof ObjectId?value.hex:String(value)).toLowerCase();if(!ObjectId.isValid(this.hex))throw Error('INVALID_SYNTHETIC_OBJECT_ID');}toString(){return this.hex;}toJSON(){return this.hex;}static isValid(v){return v instanceof ObjectId||typeof v==='string'&&/^[a-f0-9]{24}$/i.test(v);}}
const A='111111111111111111111111',B='222222222222222222222222',C='abcdefabcdefabcdefabcdef';
function bson(value){if(value instanceof ObjectId)return {$oid:value.hex};if(typeof value==='number'&&!Number.isFinite(value))return {$numberDouble:String(value)};if(Array.isArray(value))return value.map(bson);if(value&&typeof value==='object')return Object.fromEntries(Object.entries(value).map(([k,v])=>[k,bson(v)]));return value;}
function hydrate(value){if(Array.isArray(value))return value.map(hydrate);if(value&&typeof value==='object'){if(value.$oid)return new ObjectId(value.$oid);return Object.fromEntries(Object.entries(value).map(([k,v])=>[k,hydrate(v)]));}return value;}
const cases=[],add=(name,input={},options={})=>cases.push({name,input,...options});
add('defaults');add('anonymous caller',{}, {user:null});add('no aggregate rows',{}, {facet:null});
for(const value of ['CALL','CHAT','call',' chat ','VIDEO','',null,0,{},[]])add('mode '+JSON.stringify(value),{ConsultType:value});
for(const language of ['en','English',' HI ','hindi','kn','Kannada','te','Telugu','ta','Tamil','mr','Marathi','BN',' French ','',null,false,0,'\u00a0hi\ufeff'])add('language '+JSON.stringify(language),{language});
for(const language of [true,1,{},[]])add('invalid language '+JSON.stringify(language),{language});
for(const problems of [[],['  LOVE ','CAREER','',null,7,'   '], '  hEaLTh  ',null,false,{},['\u00a0money\ufeff','ßabc']])add('problems '+JSON.stringify(problems),{problems});
for(const search of ['',null,'   ','a.*b',' X ','\u00a0\ufeff',0,{},[]])add('search '+JSON.stringify(search),{search});
for(const filter of [{gender:['female'],language:['Hindi'],skills:['Career']},{skills:['Career'],expertise:['Love']},{skills:['Career'],expertise:['All']},{expertise:[]},{expertise:'Love'},{expertise:'All areas'},{gender:[],language:[],skills:[]},{gender:false,language:'',skills:0},{expertise:1},{expertise:{}},null,false,0,'str'])add('filter '+JSON.stringify(filter),{filter});
for(const online of [true,'true',false,'false',1])for(const boostType of ['',null,'CALL','CHAT','VIDEO','call',[],false])add('online '+JSON.stringify(online)+' boost '+JSON.stringify(boostType),{filter:{isOnline:online},boostType});
for(const [page,limit]of [[2,3],['2pages','4.8'],['0x2','0x10'],[null,10],['',10],['bad',10],[0,10],[-1,10],[1,0],[1,null],[1,-2],['+2','03'],[2.9,4.2],[[],[2]],['\u00a02\ufeff',2],[2147483648,10],[1e21,1],[1e-7,2]])add('pagination '+JSON.stringify([page,limit]),{page,limit});
for(const page of ['0x','-0x','+0x','0xz','0X','0x1g','08','1e2',{},false,true,'\u20092'])add('pagination prefix '+JSON.stringify(page),{page,limit:10});
add('busy duplicates and invalid ids',{}, {busy:[{consultant_id:A},{consultant_id:A},{consultant_id:C.toUpperCase()},{consultant_id:'legacy-id'},{consultant_id:null},{}],list:[{_id:{$oid:A}},{_id:{$oid:C}},{_id:'legacy-id'},{_id:null},{}]});
add('invalid page ids skip reviews',{}, {list:[{_id:'legacy-id'},{}]});add('empty page skips reviews',{}, {list:[]});
for(const value of [null,'',false,0,'12.5','0x10','0b11','0o10','invalid',[],[7],{},'Infinity','-Infinity','  5  ','\u00a05\ufeff'])add('review extras '+JSON.stringify(value),{}, {settings:{data:{AddReviews:{vip:value}}},list:[{_id:{$oid:A},extras:{group:'vip'},totalReviewsOfConsultant:9999}]});
add('missing extra group keeps default',{}, {settings:{data:{AddReviews:{other:1}}},list:[{_id:{$oid:A},extras:{group:'vip'}}]});
add('review stats are approved batch output',{}, {reviews:[{_id:{$oid:A},total:4},{_id:{$oid:B},total:8}],list:[{_id:{$oid:A}},{_id:{$oid:B}}]});
add('explicit zero extra is not default',{}, {settings:{data:{AddReviews:{vip:0}}}});
for(const user of [null,{}, {isMembership:false},{isMembership:true},{isMembership:true,planType:null,discountPercentage:null},{isMembership:true,planType:'gold',discountPercentage:12.5},{isMembership:'false'},{isMembership:[]},{isMembership:0}])add('membership '+JSON.stringify(user),{}, {user});
add('list read failure',{}, {fail:'list'});add('review read failure',{}, {fail:'reviews'});
add('ignored filters remain ignored',{region:'north',consType:'Graphologist',sort:{price:-1}});
async function observe(test){
 const events=[],busy=hydrate(test.busy||[]),settings=hydrate(Object.hasOwn(test,'settings')?test.settings:{data:{AddReviews:{vip:'25'}}});
 const list=hydrate(Object.hasOwn(test,'list')?test.list:[{_id:{$oid:A},extras:{group:'vip'}},{_id:{$oid:B}}]);
 const facets=Object.hasOwn(test,'facet')?(test.facet===null?[]:[hydrate(test.facet)]):[{list,count:[{total:13}]}];
 const models={waitlist:{find:(query,projection)=>{events.push(['find','waitlists',bson(query),bson(projection)]);return {lean:async()=>busy};}},seedMasterSchema:{findOne:query=>{events.push(['findOne','seed_masters',bson(query)]);return {lean:async()=>settings};}}};
 const aggregateOnRead=async(collection,pipeline)=>{events.push(['aggregate',collection,bson(pipeline)]);if(test.fail==='list')throw Error('SYNTHETIC_LIST_FAILURE');return facets;};
 const ratingAndReviewModel={aggregate:async pipeline=>{events.push(['aggregate','review_and_ratings',bson(pipeline)]);if(test.fail==='reviews')throw Error('SYNTHETIC_REVIEWS_FAILURE');return hydrate(test.reviews||[{_id:{$oid:A},total:3}]);}};
 const fn=vm.runInNewContext('('+functionText+')',{models,consultant:{collection:{name:'consultants'}},aggregateOnRead,ratingAndReviewModel,mongoose:{Types:{ObjectId}}},{timeout:2000});
 try{const result=await fn(test.input,'user',hydrate(Object.hasOwn(test,'user')?test.user:{isMembership:false}));return {...test,result:JSON.parse(JSON.stringify(result)),events};}catch(error){return {...test,error:error.message,events};}
}
(async()=>{const observed=[];for(const test of cases)observed.push(await observe(test));const output={sourceCommit:ref,sourceFile:'utils/classes/user.js',methodSha256:crypto.createHash('sha256').update(method).digest('hex'),scope:'Actual pinned consultantList method with synthetic query/ObjectId ports; not a real Mongo aggregate, middleware, provider or deployed environment.',cases:observed};fs.writeFileSync(path.resolve(__dirname,'../src/test/resources/consultant-list-node-735a12d.json'),JSON.stringify(output,null,2)+'\n');console.log('Generated '+observed.length+' actual-method synthetic observations');})().catch(error=>{console.error(error);process.exitCode=1;});
